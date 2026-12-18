// On-device Android/arm64 evaluation harness for Hex Hinglish + English dictation.
// Supports three compile modes so every model runs through the exact same C++ engine used in the APK:
//   (default)    whisper.cpp (Whisper Tiny, Whisper Small, Whisper Small Hinglish) with Hex's HEX_APP decode settings
//   -DTRANSCRIBE transcribe.cpp (Parakeet TDT-CTC 110M and Indic-Transcribe-Flex / Canary with language selection)
//   -DDETECT     Hex's 320-frame Whisper-tiny language router (measuring cold/warm latency and old vs new routing rules)
#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <fstream>
#include <sstream>
#include <string>
#include <sys/resource.h>
#include <vector>

#ifdef TRANSCRIBE
#include "transcribe.h"
// ARM64 Bionic requires executable TLS segments to be at least 64-byte aligned.
alignas(64) thread_local volatile int hex_bionic_tls_pad = 1;
#else
#include <ggml-cpu.h>
#include <whisper.h>
#endif

static double now_ms(clockid_t clk) {
    timespec t{};
    clock_gettime(clk, &t);
    return t.tv_sec * 1000.0 + t.tv_nsec / 1e6;
}

static bool read_wav_16k(const std::string &path, std::vector<float> &out) {
    std::ifstream f(path, std::ios::binary);
    char hdr[44];
    f.read(hdr, 44);
    if (!f || std::memcmp(hdr, "RIFF", 4) || std::memcmp(hdr + 8, "WAVEfmt ", 8)) return false;
    uint16_t fmt = 0, ch = 0, bits = 0;
    uint32_t rate = 0;
    std::memcpy(&fmt, hdr + 20, 2);
    std::memcpy(&ch, hdr + 22, 2);
    std::memcpy(&rate, hdr + 24, 4);
    std::memcpy(&bits, hdr + 34, 2);
    if (fmt != 1 || ch != 1 || rate != 16000 || bits != 16) return false;
    // Skip any extra chunks (e.g. LIST) until "data".
    f.seekg(36);
    char tag[4];
    uint32_t bytes = 0;
    while (f.read(tag, 4) && f.read(reinterpret_cast<char *>(&bytes), 4)) {
        if (std::memcmp(tag, "data", 4) == 0) break;
        f.seekg(bytes, std::ios::cur);
    }
    if (!f || !bytes || bytes % sizeof(int16_t) != 0) return false;
    std::vector<int16_t> pcm(bytes / sizeof(int16_t));
    f.read(reinterpret_cast<char *>(pcm.data()), bytes);
    if (!f) return false;
    out.resize(pcm.size());
    for (size_t i = 0; i < pcm.size(); ++i) out[i] = pcm[i] / 32768.0f;
    return true;
}

#ifdef DETECT
// Evaluates Hex's Hinglish Whisper-tiny language detector on each clip's first 3 seconds:
// outputs: id  cold_ms  warm_ms  en_p  hi_p  ur_p  top_other_lang  top_other_p  old_choice  new_choice
int main(int argc, char **argv) {
    if (argc != 4) return 2; // model_path threads list_path
    const std::string model = argv[1];
    const int threads = std::clamp(std::atoi(argv[2]), 1, 4);
    whisper_log_set([](ggml_log_level, const char *, void *) {}, nullptr);

    auto opts = whisper_context_default_params();
    opts.use_gpu = false;

    // Load once to measure cold-load + warm-cached detection side by side.
    whisper_context *warm_ctx = whisper_init_from_file_with_params_no_state(model.c_str(), opts);
    if (!warm_ctx) return 3;

    const int en_id = whisper_lang_id("en");
    const int hi_id = whisper_lang_id("hi");
    const int ur_id = whisper_lang_id("ur");
    const int max_id = whisper_lang_max_id();

    auto run_detect = [&](whisper_context *ctx, const std::vector<float> &pcm, std::vector<float> &probs) -> int {
        auto pool_params = ggml_threadpool_params_default(threads);
        ggml_threadpool *pool = threads > 1 ? ggml_threadpool_new(&pool_params) : nullptr;
        whisper_state *state = whisper_init_state(ctx);
        if (!state) {
            if (pool) ggml_threadpool_free(pool);
            return -1;
        }
        if (pool) hex_whisper_state_set_threadpool(state, pool);
        hex_whisper_state_set_audio_ctx(state, 320);
        int heard = -1;
        if (whisper_pcm_to_mel_with_state(ctx, state, pcm.data(), static_cast<int>(pcm.size()), threads) == 0) {
            heard = whisper_lang_auto_detect_with_state(ctx, state, 0, threads, probs.data());
        }
        whisper_free_state(state);
        if (pool) ggml_threadpool_free(pool);
        return heard;
    };

    std::ifstream list(argv[3]);
    std::string line;
    bool measure_cold = getenv("HEX_MEASURE_COLD") != nullptr;
    while (std::getline(list, line)) {
        std::istringstream fields(line);
        std::string id, lang;
        if (!(fields >> id >> lang)) continue;
        std::vector<float> full;
        if (!read_wav_16k("wavs/" + id + ".wav", full)) return 4;
        // HinglishLanguage.SAMPLES = 3 * 16_000 (first 3 seconds of clip).
        std::vector<float> audio(full.begin(), full.begin() + std::min<size_t>(full.size(), 3 * 16000));

        double cold_ms = -1.0;
        if (measure_cold) {
            double t0 = now_ms(CLOCK_MONOTONIC);
            whisper_context *tmp = whisper_init_from_file_with_params_no_state(model.c_str(), opts);
            std::vector<float> tmp_probs(max_id + 1, 0.0f);
            run_detect(tmp, audio, tmp_probs);
            whisper_free(tmp);
            cold_ms = now_ms(CLOCK_MONOTONIC) - t0;
        }

        std::vector<float> probs(max_id + 1, 0.0f);
        double w0 = now_ms(CLOCK_MONOTONIC);
        int heard = run_detect(warm_ctx, audio, probs);
        double warm_ms = now_ms(CLOCK_MONOTONIC) - w0;

        float en_p = en_id >= 0 ? probs[en_id] : 0.0f;
        float hi_p = hi_id >= 0 ? probs[hi_id] : 0.0f;
        float ur_p = ur_id >= 0 ? probs[ur_id] : 0.0f;
        int top_other_id = -1;
        float top_other_p = 0.0f;
        for (int i = 0; i <= max_id; ++i) {
            if (i == en_id) continue;
            if (probs[i] > top_other_p) {
                top_other_p = probs[i];
                top_other_id = i;
            }
        }
        const char *top_other_lang = top_other_id >= 0 ? whisper_lang_str(top_other_id) : "none";
        // Old rule: English >= 1.5 * top non-English language (out of all 99 languages).
        const char *old_choice = (heard >= 0 && en_p >= 1.5f * top_other_p) ? "en" : "hi-Latn";
        // New rule (commit 5df44a2c7): English >= 1.5 * (Hindi + Urdu), ignoring unrelated languages.
        const char *new_choice = (heard >= 0 && en_p >= 1.5f * (hi_p + ur_p)) ? "en" : "hi-Latn";
        printf("%s\t%.1f\t%.1f\t%.4f\t%.4f\t%.4f\t%s\t%.4f\t%s\t%s\n",
               id.c_str(), cold_ms, warm_ms, en_p, hi_p, ur_p, top_other_lang, top_other_p, old_choice, new_choice);
        fflush(stdout);
    }
    whisper_free(warm_ctx);
    return 0;
}
#else
int main(int argc, char **argv) {
    if (argc != 4) return 2; // model_path threads list_path
    const std::string model = argv[1];
    const int threads = std::clamp(std::atoi(argv[2]), 1, 8);
    const double t_load0 = now_ms(CLOCK_MONOTONIC);

#ifdef TRANSCRIBE
    if (hex_bionic_tls_pad == 0) return 99;
    transcribe_log_set([](transcribe_log_level, const char *, void *) {}, nullptr);
    transcribe_model_load_params lp;
    transcribe_model_load_params_init(&lp);
    lp.backend = TRANSCRIBE_BACKEND_CPU;
    transcribe_session_params sp;
    transcribe_session_params_init(&sp);
    sp.n_threads = threads;
    transcribe_session *ctx = nullptr;
    if (transcribe_open(model.c_str(), &lp, &sp, &ctx) != TRANSCRIBE_OK || !ctx) return 3;
#else
    whisper_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
    auto opts = whisper_context_default_params();
    opts.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(model.c_str(), opts);
    if (!ctx) return 3;
    // Match Hex's persistent Whisper threadpool so Whisper gets the exact same warm-pool advantage as in the app.
    auto pool_params = ggml_threadpool_params_default(threads);
    pool_params.paused = true;
    ggml_threadpool *pool = threads > 1 ? ggml_threadpool_new(&pool_params) : nullptr;
#endif
    const double load_ms = now_ms(CLOCK_MONOTONIC) - t_load0;

    std::ifstream list(argv[3]);
    std::string line;
    while (std::getline(list, line)) {
        std::istringstream fields(line);
        std::string id, lang;
        if (!(fields >> id >> lang)) continue;
        std::vector<float> audio;
        if (!read_wav_16k("wavs/" + id + ".wav", audio)) return 4;

        const double wall0 = now_ms(CLOCK_MONOTONIC);
        const double cpu0 = now_ms(CLOCK_PROCESS_CPUTIME_ID);
        std::string text;
        std::string status_str = "ok";

#ifdef TRANSCRIBE
        transcribe_run_params rp;
        transcribe_run_params_init(&rp);
        if (lang != "-" && lang != "none") {
            rp.language = lang.c_str();
        }
        const transcribe_status st = transcribe_run(ctx, audio.data(), static_cast<int>(audio.size()), &rp);
        const bool partial = (lang != "-" && lang != "none") &&
                             (st == TRANSCRIBE_ERR_OUTPUT_TRUNCATED || st == TRANSCRIBE_ERR_OUTPUT_REPETITION);
        if (st != TRANSCRIBE_OK && !partial) {
            status_str = "err_" + std::to_string(static_cast<int>(st));
        } else {
            const char *out = transcribe_full_text(ctx);
            if (out) text = out;
            if (partial) status_str = (st == TRANSCRIBE_ERR_OUTPUT_TRUNCATED) ? "truncated" : "repetition";
        }
#else
        auto p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        const int count = static_cast<int>(audio.size());
        p.n_threads = threads;
        p.language = (lang == "auto") ? "auto" : lang.c_str();
        p.no_context = true;
        p.no_timestamps = count <= 30 * 16000;
        p.suppress_nst = true;
        p.print_progress = p.print_special = p.print_timestamps = p.print_realtime = false;
        // Exact HEX_APP window + token cap from hexspeech.cpp.
        const int speech = static_cast<int>(std::ceil(count * 50.0 / 16000));
        const int frames = count <= 8 * 16000
                               ? std::min(512, (speech + 192 + 63) / 64 * 64)
                               : (speech + 640 + 63) / 64 * 64;
        if (frames < 1500) p.audio_ctx = frames;
        p.max_tokens = std::min(220, static_cast<int>(std::ceil(std::min(count, 30 * 16000) * 15.0 / 16000)) + 16);
        p.greedy.best_of = 1;
        p.temperature = -0.8f;
        p.temperature_inc = 1.0f;

        whisper_state *state = whisper_init_state(ctx);
        if (!state) return 5;
        if (pool) hex_whisper_state_set_threadpool(state, pool);
        if (whisper_full_with_state(ctx, state, p, audio.data(), count) != 0) {
            status_str = "err";
        } else {
            for (int i = 0; i < whisper_full_n_segments_from_state(state); ++i)
                text += whisper_full_get_segment_text_from_state(state, i);
        }
        whisper_free_state(state);
#endif
        for (char &c : text) if (c == '\t' || c == '\n' || c == '\r') c = ' ';
        rusage u{};
        getrusage(RUSAGE_SELF, &u);
        printf("%s\t%.1f\t%.1f\t%.1f\t%ld\t%s\t%s\n",
               id.c_str(),
               now_ms(CLOCK_MONOTONIC) - wall0,
               now_ms(CLOCK_PROCESS_CPUTIME_ID) - cpu0,
               load_ms,
               u.ru_maxrss,
               status_str.c_str(),
               text.c_str());
        fflush(stdout);
    }

#ifdef TRANSCRIBE
    transcribe_close(ctx);
#else
    if (pool) ggml_threadpool_free(pool);
    whisper_free(ctx);
#endif
    return 0;
}
#endif
