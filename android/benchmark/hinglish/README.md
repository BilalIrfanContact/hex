# Hex Android Hinglish & English On-Device ASR Evaluation

Reproducible on-device evaluation comparing 5 quantized speech models and Hex's Android inference optimizations on real, naturally spoken English, Roman Urdu, and code-switched Urdu+English dictation.

## Setup

- **Device:** Google Pixel 7a (Google Tensor, 8 cores: 4 little `0-3`, 2 mid `4-5`, 2 big `6-7`)
- **Execution:** Native ARM64 binaries (`eval_native.cpp`) linked against the exact `whisper.cpp` and `transcribe.cpp` static libraries shipped in the APK, run with 4 threads pinned to fast cores (`taskset f0`).
- **Corpus ([`corpus.tsv`](corpus.tsv)):** 30 real voice recordings (165.25 s total, 16 kHz mono PCM16, mild real-world ambient noise):
  - **10 Pure English** (`en01`–`en10`, 3.2–5.8 s)
  - **8 Everyday Roman Urdu** (`ur01`–`ur08`, 2.4–3.7 s)
  - **8 Mixed Urdu + English / Tech** (`mix01`–`mix08`, 2.6–4.4 s)
  - **4 Long Multi-Sentence** (`long01`–`long02` English, `long03`–`long04` Mixed, 15.6–19.2 s)
- **Private audio:** Raw `.wav` recordings are kept out of git; only ground-truth references, raw `.tsv` outputs, and scoring code are committed.
- **Metrics:**
  - **Strict WER:** Exact micro-averaged word error rate (`sum(edit_distance) / sum(ref_words)`).
  - **Norm WER:** Micro-averaged WER normalizing only Roman-Urdu spelling equivalences (e.g. `nahi`/`nahin`, `kyunki`/`kyonki`), spoken numbers/times (`5 pm`/`five pm`), and Canary's SentencePiece contraction spacing (`let s` → `let's`). Both Strict and Norm WER are reported side by side.
  - **Tech %:** Retention of 69 English/engineering terms across mixed Urdu+English clips (`PR`, `API`, `database`, `merge`, `latency`, `cache`, `on-device`, etc.).
  - **Latin %:** Share of alphabetic characters in Latin script on Urdu/Mixed clips (exposes Devanagari/Perso-Arabic script drift).

## Eval 1: 5-Model Comparison (30 Clips on Pixel 7a)

| Model | Size | Norm WER (All) | Strict WER (All) | EN (Norm) | Urdu (Norm) | Mix (Norm) | Long (Norm) | Tech % | Latin % (Ur/Mix) | Short p50 | RTF | Load | Peak RAM |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| Whisper Tiny Q5_1 (`en`) | 31 MB | 95.9% | 98.6% | 162.2%* | 99.0% | 101.8% | 50.7% | 44% | 100% | 316 ms | 0.09 | 77 ms | 124 MiB |
| Whisper Small Q5_1 (`en`) | 181 MB | 54.4% | 55.9% | 7.4% | 106.2% | 92.8% | 41.1% | 81% | 100% | 2,517 ms | 0.72 | 416 ms | 429 MiB |
| Whisper Small Q5_1 (`auto`) | 181 MB | 73.4% | 74.7% | 8.1% | 118.8% | 158.6% | 50.7% | 0% | 0% | 16,198 ms | 3.32 | 305 ms | 428 MiB |
| Whisper Small Hinglish Q5_0 | 167 MB | 18.4% | 23.3% | 17.8% | 29.2% | 21.6% | 12.3% | 71% | 100% | 3,211 ms | 0.84 | 516 ms | 413 MiB |
| Parakeet TDT-CTC 110M Q8_0 | 129 MB | 49.6% | 51.2% | 8.9% | 96.9% | 77.5% | 39.7% | 69% | 100% | 201 ms | 0.06 | 220 ms | 280 MiB |
| Indic-Flex Q4_K_M (`hi-Latn`) | 850 MB | 9.3% | 16.0% | 18.5% | 4.2% | 6.3% | 7.3% | 87% | 100% | 2,942 ms† | 0.80† | 1,064 ms | 1,429 MiB |
| **Indic-Flex Q4_K_M (routed)** | **850 MB** | **5.9%** | **12.5%** | **7.4%** | **4.2%** | **6.3%** | **5.5%** | **87%** | **100%** | **1,734 ms‡** | **0.51‡** | **868 ms** | **1,577 MiB** |

- \* Whisper Tiny got stuck in repetition loops on 4 of 10 noisy English clips (`en04`, `en07`, `en09`, `en10`), pushing EN WER above 100%.
- † Measured consecutively at the tail end of a 21-minute continuous 100%-CPU sweep (thermally warm Pixel 7a).
- ‡ Cool-phone paired measurement on the 14-clip subset (`indic-flex-v82-paired.tsv`, short clips 1.37–2.38 s, p50 1.73 s, RTF 0.51).

### Key Takeaways

- **Parakeet 110M** is blazingly fast (**201 ms p50**, **0.06x RTF**) and strong on pure English (**8.9% Norm WER**), but completely unusable for Roman Urdu (**96.9%**) and code-switched speech (**77.5%**).
- **Stock Whisper Small** fails Urdu/Mixed in both modes: forcing `en` silently translates Urdu into English (**106.2% Urdu WER**), while `auto` switches into Devanagari/Perso-Arabic (**0% Latin script**, **0% English tech-term retention**, **16.2 s p50**).
- **Whisper Small Hinglish Q5_0** (the earlier fine-tuned model) outputs Roman script, but has **7× higher Urdu WER** (**29.2%** vs **4.2%**), **3.4× higher Mixed WER** (**21.6%** vs **6.3%**), loops on `ur03`, and drops English tech terms (`"is branch ... merge"` → `"spanish ... march"`).
- **Indic-Transcribe-Flex Q4_K_M + Whisper-tiny Router** wins across every category: **4.2% Urdu**, **6.3% Mixed** (**87% tech terms**, **100% Latin script**), and **7.4% Pure English** (matching stock Whisper Small and cutting raw `hi-Latn`'s 18.5% English error by **60%**).

## Eval 2: ARM64 SIMD Kernel Optimization (`armv8-a` vs `armv8.2-a+dotprod+fp16`)

Measured back-to-back on 14 paired clips (`en01`–`en04`, `ur01`–`ur04`, `mix01`–`mix04`, `long01`, `long03`) on Pixel 7a:

| Build Target | Total Decode Time (14 clips) | Speedup | Latency Change |
|---|---:|---:|---:|
| `armv8-a` (baseline) | 86,072 ms | 1.00× | — |
| **`armv8.2-a+dotprod+fp16`** | **39,584 ms** | **2.17×** | **−54.0%** |

## Eval 3: Language Router (`en` vs `hi-Latn`, 30 Clips)

| Detector Configuration | Overall Routing Acc | Pure EN Acc | Urdu/Mix Acc | Median Latency (p50) |
|---|---:|---:|---:|---:|
| Old (`en >= 1.5 * top_other_99`, cold reload) | 93.3% (28/30) | 91.7% (11/12) | 94.4% (17/18) | 279 ms |
| **New (`en >= 1.5 * (hi + ur)`, warm cache)** | **96.7% (29/30)** | **100.0% (12/12)** | **94.4% (17/18)** | **187 ms (−33%)** |

On `en05` (*"Don't forget to pull the latest changes before you open a new branch."*), Whisper-tiny assigned Telugu `te = 0.2515` against `en = 0.3486`, falsely tripping the old 99-language rule into `hi-Latn`. Comparing English only against combined Hindi + Urdu (`hi + ur = 0.1148`) eliminated the false alarm cleanly.

## Eval 4: Long-Audio Early-Stretch Chunking (`long01`–`long04`, 15.6–19.2 s)

Simulates Hex's live background decoding (`SpeechStretches.kt`) using each chunk's real Pixel 7a decode latency:

| Chunking Mode | Avg Wait After ✓ | Reduction vs Single-Pass | Long Norm WER | Long Strict WER |
|---|---:|---:|---:|---:|
| Single-pass (decode after ✓) | 12,497 ms | — | 5.5% | 11.9% |
| Early stretches (`MIN_SPEECH_MS = 6000`) | 8,359 ms | −33.1% | 5.9% | 11.4% |
| **Early stretches (`MIN_SPEECH_MS = 4000`)** | **6,199 ms** | **−50.4%** | **5.5%** | **11.0%** |

On `long04` (18.25 s mixed Urdu+English), lowering the cutoff from 6 s to 4 s cut post-stop wait from **13.6 s → 9.5 s → 4.0 s** (**3.4× faster** perceived response) with identical accuracy.

## Re-scoring Locally

```sh
python3 android/benchmark/hinglish/score.py android/benchmark/hinglish/results/pixel7a
```
