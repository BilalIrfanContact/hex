#include <jni.h>
#include <android/log.h>
#include <sched.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <new>
#include <string>
#include <vector>

#include "transcribe.h"

// A Labs model through transcribe.cpp, on the CPU only, from the file ModelStore verified. Each library built from this
// (CMakeLists.txt) runs one model for one Kotlin object, HEX_JNI_CLASS, and is loaded only while that model's switch is on:
// Parakeet, Faster English dictation; Hinglish, Hinglish dictation.
#define HEX_JNI_JOIN(type, method) Java_ly_anoma_hex_speech_##type##_##method
#define HEX_JNI_NAME(type, method) HEX_JNI_JOIN(type, method)
#define HEX_JNI(method) HEX_JNI_NAME(HEX_JNI_CLASS, method)
#define HEX_TEXT(name) #name
#define HEX_NAME(name) HEX_TEXT(name)

// The dictation the person discarded (✕, or Home's Cancel), by MicCapture's job number, as in hexspeech.cpp.
// transcribe.cpp asks before each stretch of speech it decodes, so a discarded dictation ends there.
static std::atomic<jlong> abandoned{0};
// Why the last load failed (transcribe_status), so the app can tell running out of memory from an unusable file.
static std::atomic<int> failure{TRANSCRIBE_OK};

// The cores the loaded model decodes on, a bit for each (0: wherever Android puts it), and its threads.
static std::atomic<jlong> fast_cores{0};
static std::atomic<int> decode_threads{1};

// Keeps this thread on the fast cores Android's current cpuset allows while a decode runs, and with it any ggml worker
// threads created from it: left alone, workers land on little cores and the rest wait for them. When Android's foreground
// cpuset exposes at least two fast cores (e.g. cores 4-5 in 0-5 while the floating mic runs over another app), keeps that
// pin so Canary matches its thread count to those fast cores instead of mixing in tiny cores. Never touches the UI thread;
// restores the thread's original affinity on exit.
struct FastCores {
    cpu_set_t before;
    bool moved = false;
    jlong active_mask = 0;
    int active_count = 0;
    FastCores() {
        if (sched_getaffinity(0, sizeof(before), &before) != 0) return;
        active_count = CPU_COUNT(&before);
        for (int core = 0; core < 64; ++core) if (CPU_ISSET(core, &before)) active_mask |= static_cast<jlong>(1) << core;
        const jlong cores = fast_cores.load();
        if (!cores || gettid() == getpid()) return;
        cpu_set_t wanted, got;
        CPU_ZERO(&wanted);
        for (int core = 0; core < 64; ++core) if (cores >> core & 1) CPU_SET(core, &wanted);
        moved = sched_setaffinity(0, sizeof(wanted), &wanted) == 0;
        if (!moved) return;
        if (sched_getaffinity(0, sizeof(got), &got) != 0) { restore(); return; }
        const int got_count = CPU_COUNT(&got);
        const int min_fast = std::min(decode_threads.load(), 2);
        if (got_count < min_fast) { restore(); return; }
        active_count = got_count;
        active_mask = 0;
        for (int core = 0; core < 64; ++core) if (CPU_ISSET(core, &got)) active_mask |= static_cast<jlong>(1) << core;
    }
    void restore() { if (moved) sched_setaffinity(0, sizeof(before), &before); moved = false; }
    ~FastCores() { restore(); }
};

extern "C" JNIEXPORT jlong JNICALL
HEX_JNI(load)(JNIEnv *env, jobject, jstring file, jint threads, jlong cores) {
    try {
        fast_cores.store(cores);
        // Nothing transcribe.cpp logs reaches logcat: some of it names words it heard.
        static const bool quiet = [] { transcribe_log_set([](transcribe_log_level, const char *, void *) {}, nullptr); return true; }();
        (void) quiet;
        const char *path = env->GetStringUTFChars(file, nullptr);
        if (!path) { failure.store(TRANSCRIBE_ERR_OOM); return 0; }
        transcribe_model_load_params load;
        transcribe_model_load_params_init(&load);
        load.backend = TRANSCRIBE_BACKEND_CPU;
        transcribe_session_params options;
        transcribe_session_params_init(&options);
        options.n_threads = std::clamp<int>(threads, 1, 4);
        decode_threads.store(options.n_threads);
        transcribe_session *session = nullptr;
        transcribe_status status = TRANSCRIBE_ERR_OOM;
        try {
            status = transcribe_open(path, &load, &options, &session);
        } catch (const std::bad_alloc &) {
            env->ReleaseStringUTFChars(file, path);
            failure.store(TRANSCRIBE_ERR_OOM);
            return 0;
        } catch (...) {
            env->ReleaseStringUTFChars(file, path);
            failure.store(-1);
            return 0;
        }
        env->ReleaseStringUTFChars(file, path);
        failure.store(status);
        return status == TRANSCRIBE_OK ? reinterpret_cast<jlong>(session) : 0;
    } catch (const std::bad_alloc &) {
        failure.store(TRANSCRIBE_ERR_OOM);
        return 0;
    } catch (...) {
        failure.store(-1);
        return 0;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
HEX_JNI(outOfMemory)(JNIEnv *, jobject) { return failure.load() == TRANSCRIBE_ERR_OOM; }

extern "C" JNIEXPORT void JNICALL
HEX_JNI(free)(JNIEnv *, jobject, jlong handle) {
    try { transcribe_close(reinterpret_cast<transcribe_session *>(handle)); } catch (...) {}
}

extern "C" JNIEXPORT void JNICALL
HEX_JNI(abort)(JNIEnv *, jobject, jlong job) { abandoned.store(job); }

// [language] is the one Hinglish dictation's model writes in; Parakeet writes English only and is given none.
extern "C" JNIEXPORT jbyteArray JNICALL
HEX_JNI(decode)(JNIEnv *env, jobject, jlong handle, jshortArray samples, jint count, jstring language,
                                          jobjectArray vocabulary, jlong job) {
    try {
    auto session = reinterpret_cast<transcribe_session *>(handle);
    if (!session || !samples || count < 1 || count > env->GetArrayLength(samples)) return nullptr;
    std::vector<float> pcm(count);
    jshort page[2048];
    for (int i = 0; i < count; i += 2048) {
        const int n = std::min(2048, count - i);
        env->GetShortArrayRegion(samples, i, n, page);
        if (env->ExceptionCheck()) return nullptr;
        for (int j = 0; j < n; ++j) pcm[i + j] = page[j] / 32768.0f;
    }
    // Custom vocabulary: transcribe.cpp rescores Parakeet's reading of these terms, in priority order.
    std::vector<std::string> terms;
    const jsize n = vocabulary ? env->GetArrayLength(vocabulary) : 0;
    for (jsize i = 0; i < n; ++i) {
        auto term = static_cast<jstring>(env->GetObjectArrayElement(vocabulary, i));
        if (!term) continue;
        const char *chars = env->GetStringUTFChars(term, nullptr);
        if (chars) { terms.emplace_back(chars); env->ReleaseStringUTFChars(term, chars); }
        env->DeleteLocalRef(term);
        if (env->ExceptionCheck()) return nullptr;
    }
    std::vector<const char *> words;
    for (const auto &term : terms) words.push_back(term.c_str());
    transcribe_run_params params;
    transcribe_run_params_init(&params);
    params.vocabulary = words.empty() ? nullptr : words.data();
    params.n_vocabulary = static_cast<int32_t>(words.size());
    std::string written;
    if (language) {
        const char *code = env->GetStringUTFChars(language, nullptr);
        if (!code) return nullptr;
        written = code;
        env->ReleaseStringUTFChars(language, code);
        params.language = written.c_str();
    } else {
        // Each word's start and end, for SentenceEnds (Kotlin): the text is the same with or without them, and they cost
        // no measurable time.
        params.timestamps = TRANSCRIBE_TIMESTAMPS_WORD;
    }
    struct AbortGuard {
        transcribe_session *s;
        ~AbortGuard() { transcribe_set_abort_callback(s, nullptr, nullptr); }
    } clear_abort{session};
    transcribe_set_abort_callback(session, [](void *mine) { return abandoned.load() == *static_cast<const jlong *>(mine); }, &job);
#ifndef NDEBUG
    const auto started = std::chrono::steady_clock::now();
#endif
    jlong used_cpus = 0;
    int used_threads = 0;
    const transcribe_status status = [&] {
        FastCores kept;
        used_cpus = kept.active_mask;
        used_threads = std::min(decode_threads.load(), std::max(1, kept.active_count));
        return transcribe_run(session, pcm.data(), count, &params);
    }();
#ifndef NDEBUG
    // As hexspeech.cpp's line: the engine and outcome only, never audio or words.
    const auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - started).count();
    __android_log_print(ANDROID_LOG_DEBUG, "HexSpeech", HEX_NAME(HEX_JNI_CLASS) " %s %s in %lld ms, %d samples, %d terms, %d threads on 0x%llx",
                        language ? written.c_str() : "en",
                        status == TRANSCRIBE_OK ? "complete" : status == TRANSCRIBE_ERR_ABORTED ? "abandoned" : "failed",
                        static_cast<long long>(ms), count, static_cast<int>(words.size()), used_threads,
                        static_cast<unsigned long long>(used_cpus));
#endif
    // Hinglish dictation has no second model to try: what was heard before a decode ran too long or began repeating
    // itself is kept.
    const bool partial = language && (status == TRANSCRIBE_ERR_OUTPUT_TRUNCATED || status == TRANSCRIBE_ERR_OUTPUT_REPETITION);
    if (status != TRANSCRIBE_OK && !partial) return nullptr;
    const char *text = transcribe_full_text(session);
    if (!text) return nullptr;
    // The text on the first line, then one "start\tend\tword" line (milliseconds) per word.
    std::string bytes(text);
    for (char &ch : bytes) if (ch == '\n') ch = ' ';
    const int n_words = transcribe_n_words(session);
    for (int i = 0; i < n_words; ++i) {
        transcribe_word word;
        transcribe_word_init(&word);
        if (transcribe_get_word(session, i, &word) != TRANSCRIBE_OK || !word.text) continue;
        bytes += '\n' + std::to_string(word.t0_ms) + '\t' + std::to_string(word.t1_ms) + '\t' + word.text;
    }
    // JNI's modified UTF-8 is not standard UTF-8 (notably for supplementary code points).
    auto result = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(bytes.size()), reinterpret_cast<const jbyte *>(bytes.data()));
    return result;
    } catch (...) {
        return nullptr;
    }
}
