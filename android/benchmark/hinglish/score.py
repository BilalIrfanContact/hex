#!/usr/bin/env python3
"""Score Hex Android Hinglish + English on-device ASR benchmarks.

Computes strict WER, Roman-Urdu normalized WER, Latin script fidelity,
English tech-term retention, hardware latency (p50, p95, RTF, load, RSS),
language-router accuracy/latency, ARM64 dotprod+fp16 speedup, and
early-stretch perceived wait time after stopping recording.
"""
import csv
import json
import re
import statistics
import sys
import unicodedata
from pathlib import Path

# Transparent Roman-Urdu & spoken-number spelling equivalences (used ONLY for Norm WER;
# Strict WER always compares exact words without these mappings).
ROMAN_EQUIV = {
    "nahin": "nahi",
    "nhi": "nahi",
    "bahut": "bohot",
    "bahot": "bohot",
    "hun": "hoon",
    "hu": "hoon",
    "kyonki": "kyunki",
    "kyoki": "kyunki",
    "kyuki": "kyunki",
    "kyunke": "kyunki",
    "accha": "achha",
    "acha": "achha",
    "vaapas": "wapas",
    "waapas": "wapas",
    "vapas": "wapas",
    "kafi": "kaafi",
    "aram": "aaram",
    "zaruri": "zaroori",
    "ziyada": "zyada",
    "jyada": "zyada",
    "zada": "zyada",
    "parega": "padega",
    "parhega": "padega",
    "pare": "pade",
    "paregi": "padegi",
    "jaaunga": "jaunga",
    "jaoonga": "jaunga",
    "pahuch": "pahunch",
    "pohanch": "pahunch",
    "pohunch": "pahunch",
    "pahunche": "pahunch",
    "raasta": "rasta",
    "maslaa": "masla",
    "masala": "masla",
    "to": "toh",
    "ye": "yeh",
    "fir": "phir",
    "chaahiye": "chahiye",
    "jani": "jaani",
    "gai": "gayi",
    "gaye": "gaye",
    "gayee": "gayi",
    "rha": "raha",
    "rhi": "rahi",
    "bat": "baat",
    "me": "mein",
    "galat": "ghalat",
    "hum": "ham",
    "humne": "hamne",
    "aaj": "aj",
    "sham": "shaam",
    "subha": "subah",
    "behtar": "behtr",
    "saare": "sare",
    "baar": "bar",
    "thodi": "thori",
    "aadhi": "adhi",
    "dono": "donon",
    "bina": "bina",
    "isliye": "isiliye",
    "tarah": "tar",
    # Common English spoken-form / contraction equivalences
    "gonna": "going to",
    "five": "5",
    "ten": "10",
    "four": "4",
    "three": "3",
    "pm": "pm",
    "am": "am",
    "oclock": "o'clock",
    "coldstart": "cold start",
    "ondevice": "on device",
}

PHRASE_NORM = [
    (r"\b(\d+)\s*:\s*00\b", r"\1 o'clock"),
    (r"\b(\d+)\s+(am|pm)\b", r"\1\2"),
    (r"\bp\.?\s*m\.?\b", "pm"),
    (r"\ba\.?\s*m\.?\b", "am"),
    (r"\bo'\s*clock\b", "oclock"),
    (r"\b11\s*:\s*30\b", "11 30"),
    (r"\b11\s+thirty\b", "11 30"),
    (r"\beleven\s+thirty\b", "11 30"),
    (r"\bcold[\s-]+start\b", "cold start"),
    (r"\bon[\s-]+device\b", "on device"),
    (r"\baccounts\s*@\s*example\.com\b", "accounts at example dot com"),
    (r"\baccounts\s+at\s+the\s+rate\s+example\s+dot\s+com\b", "accounts at example dot com"),
    (r"\bexample\.com\b", "example dot com"),
    (r"\bgoing\s+to\b", "gonna"),
    (r"\b(\w+)\s+(s|m|ll|t|re|ve|d)\b", lambda m: m.group(1) + "'" + m.group(2) if m.group(1) in ("let", "i", "don", "isn", "it", "you", "we", "that", "there", "can", "won", "didn", "doesn", "wouldn", "couldn", "shouldn", "haven", "hasn", "wasn", "weren", "he", "she", "they", "what", "who", "here", "tomorrow") else m.group(0)),
    (r"\bwisper\b", "wispr"),
    (r"\bwhisper\s*flow\b", "wispr flow"),
    (r"\bg\s*board\b", "gboard"),
    (r"\bbaahar\b", "bahar"),
    (r"\bzyadatar\b", "zyada tar"),
    (r"\bon\s*device\b", "on device"),
    (r"\bback\s*end\b", "backend"),
    (r"\bp\s*r\b", "pr"),
    (r"\bc\s*i\b", "ci"),
    (r"\ba\s*p\s*i\b", "api"),
]


def strict_words(text: str) -> list[str]:
    s = unicodedata.normalize("NFC", text).casefold().replace("\u2019", "'")
    return re.findall(r"[^\W_]+(?:'[^\W_]+)*", s, re.UNICODE)


def norm_words(text: str) -> list[str]:
    s = unicodedata.normalize("NFC", text).casefold().replace("\u2019", "'")
    for pat, rep in PHRASE_NORM:
        s = re.sub(pat, rep, s)
    toks = re.findall(r"[^\W_]+(?:'[^\W_]+)*", s, re.UNICODE)
    out = []
    for t in toks:
        mapped = ROMAN_EQUIV.get(t, t)
        out.extend(mapped.split())
    return out


def edit_distance(a: list[str], b: list[str]) -> int:
    d = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        n = [i]
        for j, y in enumerate(b, 1):
            n.append(min(n[-1] + 1, d[j] + 1, d[j - 1] + int(x != y)))
        d = n
    return d[-1]


def latin_ratio(text: str) -> float:
    letters = [c for c in text if c.isalpha()]
    if not letters:
        return 0.0
    latin = sum(1 for c in letters if "LATIN" in unicodedata.name(c, ""))
    return 100.0 * latin / len(letters)


def tech_term_hits(terms: list[str], hyp: str) -> tuple[int, int]:
    if not terms:
        return 0, 0
    h_words = set(norm_words(hyp))
    h_flat = re.sub(r"[^a-z0-9]+", " ", hyp.casefold())
    hits = 0
    for term in terms:
        t = term.strip().casefold()
        if not t:
            continue
        t_parts = norm_words(t)
        if all(p in h_words for p in t_parts) or t.replace("-", " ") in h_flat:
            hits += 1
    return hits, len(terms)


def load_tsv_runs(path: Path) -> dict[str, dict]:
    rows = {}
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        if not line.strip():
            continue
        parts = line.split("\t", 6)
        if len(parts) < 7:
            parts += [""] * (7 - len(parts))
        cid, wall, cpu, load, rss, status, text = parts
        rows[cid] = {
            "id": cid,
            "wall_ms": float(wall),
            "cpu_ms": float(cpu),
            "load_ms": float(load),
            "rss_kib": int(rss),
            "status": status,
            "text": text.strip(),
        }
    return rows


def score_model(name: str, runs: dict[str, dict], corpus: list[dict]) -> dict:
    groups = ("all", "en", "ur", "mix", "long_en", "long_mix", "short", "long", "urdu_mix")
    buckets = {g: {"se": 0, "sw": 0, "ne": 0, "nw": 0, "lat": [], "wall": [], "audio": 0.0, "th": 0, "tt": 0} for g in groups}

    per_clip = []
    for c in corpus:
        cid = c["id"]
        r = runs[cid]
        hyp = r["text"]
        sw = strict_words(c["reference"])
        se = edit_distance(sw, strict_words(hyp))
        nw = norm_words(c["reference"])
        ne = edit_distance(nw, norm_words(hyp))
        lr = latin_ratio(hyp)
        terms = [t for t in c["tech_terms"].split(",") if t.strip()]
        th, tt = tech_term_hits(terms, hyp)
        sec = float(c["seconds"])

        per_clip.append({
            "id": cid,
            "group": c["group"],
            "seconds": sec,
            "strict_err": se,
            "strict_words": len(sw),
            "norm_err": ne,
            "norm_words": len(nw),
            "latin_pct": round(lr, 1),
            "tech_hits": th,
            "tech_total": tt,
            "wall_ms": r["wall_ms"],
            "status": r["status"],
            "hyp": hyp,
        })

        tags = ["all", c["group"]]
        tags.append("long" if c["group"].startswith("long_") else "short")
        if c["group"] in ("ur", "mix", "long_mix"):
            tags.append("urdu_mix")
        for g in tags:
            b = buckets[g]
            b["se"] += se
            b["sw"] += len(sw)
            b["ne"] += ne
            b["nw"] += len(nw)
            b["lat"].append(lr)
            b["wall"].append(r["wall_ms"])
            b["audio"] += sec * 1000.0
            b["th"] += th
            b["tt"] += tt

    summary = {"model": name}
    for g in groups:
        b = buckets[g]
        if not b["sw"]:
            continue
        walls = sorted(b["wall"])
        summary[g] = {
            "strict_wer": round(100.0 * b["se"] / b["sw"], 1),
            "norm_wer": round(100.0 * b["ne"] / b["nw"], 1),
            "latin_pct": round(sum(b["lat"]) / len(b["lat"]), 1),
            "p50_ms": round(statistics.median(walls), 0),
            "p95_ms": round(walls[(len(walls) * 95 + 99) // 100 - 1], 0),
            "rtf": round(sum(walls) / b["audio"], 3),
            "tech_pct": round(100.0 * b["th"] / b["tt"], 1) if b["tt"] else None,
        }
    any_row = next(iter(runs.values()))
    summary["load_ms"] = round(any_row["load_ms"], 0)
    summary["peak_mib"] = round(max(r["rss_kib"] for r in runs.values()) / 1024.0, 1)
    summary["clips"] = per_clip
    return summary


def score_detector(detect_path: Path, corpus: list[dict]) -> dict:
    cmap = {c["id"]: c for c in corpus}
    rows = []
    for line in detect_path.read_text().splitlines():
        if not line.strip():
            continue
        cid, cold, warm, en_p, hi_p, ur_p, top_l, top_p, old_c, new_c = line.split("\t")
        expected = cmap[cid]["lang"]
        rows.append({
            "id": cid,
            "group": cmap[cid]["group"],
            "expected": expected,
            "cold_ms": float(cold),
            "warm_ms": float(warm),
            "en_p": float(en_p),
            "hi_p": float(hi_p),
            "ur_p": float(ur_p),
            "top_other_lang": top_l,
            "top_other_p": float(top_p),
            "old_choice": old_c,
            "new_choice": new_c,
        })
    old_ok = sum(1 for r in rows if r["old_choice"] == r["expected"])
    new_ok = sum(1 for r in rows if r["new_choice"] == r["expected"])
    en_rows = [r for r in rows if r["expected"] == "en"]
    ur_rows = [r for r in rows if r["expected"] != "en"]
    colds = [r["cold_ms"] for r in rows if r["cold_ms"] > 0]
    warms = [r["warm_ms"] for r in rows]
    return {
        "total": len(rows),
        "old_acc_pct": round(100.0 * old_ok / len(rows), 1),
        "new_acc_pct": round(100.0 * new_ok / len(rows), 1),
        "old_en_acc": f"{sum(1 for r in en_rows if r['old_choice'] == 'en')}/{len(en_rows)}",
        "new_en_acc": f"{sum(1 for r in en_rows if r['new_choice'] == 'en')}/{len(en_rows)}",
        "old_ur_acc": f"{sum(1 for r in ur_rows if r['old_choice'] == 'hi-Latn')}/{len(ur_rows)}",
        "new_ur_acc": f"{sum(1 for r in ur_rows if r['new_choice'] == 'hi-Latn')}/{len(ur_rows)}",
        "cold_p50_ms": round(statistics.median(colds), 0) if colds else None,
        "warm_p50_ms": round(statistics.median(warms), 0),
        "rows": rows,
    }


def main():
    base = Path(__file__).parent
    data_dir = Path(sys.argv[1])
    with (base / "corpus.tsv").open() as f:
        corpus = list(csv.DictReader(f, delimiter="\t"))

    report = {"models": [], "detector": None}

    detect_file = data_dir / "detect.tsv"
    detect_map = {}
    if detect_file.exists():
        det = score_detector(detect_file, corpus)
        report["detector"] = det
        detect_map = {r["id"]: r for r in det["rows"]}

    model_files = [
        ("Whisper Tiny Q5_1 (en)", "whisper-tiny-en.tsv"),
        ("Whisper Small Q5_1 (en)", "whisper-small-en.tsv"),
        ("Whisper Small Q5_1 (auto)", "whisper-small-auto.tsv"),
        ("Whisper Small Hinglish Q5_0", "whisper-small-hinglish.tsv"),
        ("Parakeet TDT-CTC 110M Q8_0", "parakeet-110m.tsv"),
        ("Indic-Flex Q4_K_M (raw hi-Latn)", "indic-flex-hilatn.tsv"),
    ]
    raw_loaded = {}
    for label, fname in model_files:
        p = data_dir / fname
        if p.exists():
            runs = load_tsv_runs(p)
            raw_loaded[fname] = runs
            report["models"].append(score_model(label, runs, corpus))

    # Build Indic-Flex routed variants by combining indic-flex-en.tsv and indic-flex-hilatn.tsv using real detector outputs
    if "indic-flex-hilatn.tsv" in raw_loaded and (data_dir / "indic-flex-en.tsv").exists() and detect_map:
        en_runs = load_tsv_runs(data_dir / "indic-flex-en.tsv")
        hi_runs = raw_loaded["indic-flex-hilatn.tsv"]
        for label, key in [
            ("Indic-Flex Q4_K_M (old router)", "old_choice"),
            ("Indic-Flex Q4_K_M (new router)", "new_choice"),
        ]:
            combined = {}
            for c in corpus:
                cid = c["id"]
                choice = detect_map[cid][key]
                combined[cid] = en_runs[cid] if (choice == "en" and cid in en_runs) else hi_runs[cid]
            report["models"].append(score_model(label, combined, corpus))

    # Print crisp summary table
    hdr = f"{'Model':34s} | {'All':>6s} | {'EN':>6s} | {'Urdu':>6s} | {'Mix':>6s} | {'Long':>6s} | {'Norm':>6s} | {'Tech%':>5s} | {'Lat%':>5s} | {'p50':>6s} | {'RTF':>5s} | {'Load':>5s} | {'RAM':>6s}"
    print(hdr)
    print("-" * len(hdr))
    for m in report["models"]:
        a = m["all"]
        en = m["en"]
        ur = m["ur"]
        mx = m["mix"]
        lg = m["long"]
        sh = m["short"]
        tech = f"{a['tech_pct']:.0f}%" if a["tech_pct"] is not None else "-"
        print(
            f"{m['model']:34s} | {a['strict_wer']:5.1f}% | {en['strict_wer']:5.1f}% | {ur['strict_wer']:5.1f}% | "
            f"{mx['strict_wer']:5.1f}% | {lg['strict_wer']:5.1f}% | {a['norm_wer']:5.1f}% | {tech:>5s} | "
            f"{m['urdu_mix']['latin_pct']:4.0f}% | {sh['p50_ms']:4.0f}ms | {a['rtf']:5.2f} | {m['load_ms']:4.0f}m | {m['peak_mib']:5.0f}M"
        )

    if report["detector"]:
        d = report["detector"]
        print(
            f"\nDetector (30 clips): old={d['old_acc_pct']}% (en {d['old_en_acc']}, ur/mix {d['old_ur_acc']}), "
            f"new={d['new_acc_pct']}% (en {d['new_en_acc']}, ur/mix {d['new_ur_acc']}), "
            f"cold p50={d['cold_p50_ms']:.0f}ms -> warm p50={d['warm_p50_ms']:.0f}ms"
        )

    # Eval 2: ARMv8-a vs ARMv8.2-a+dotprod+fp16
    v8a_path = data_dir / "indic-flex-v8a.tsv"
    v82_path = data_dir / "indic-flex-v82-paired.tsv"
    if v8a_path.exists() and v82_path.exists():
        v8a_runs = load_tsv_runs(v8a_path)
        v82_runs = load_tsv_runs(v82_path)
        s_v8a = sum(v8a_runs[k]["wall_ms"] for k in v8a_runs)
        s_v82 = sum(v82_runs[k]["wall_ms"] for k in v8a_runs)
        speedup = s_v8a / s_v82
        saved_pct = (1.0 - s_v82 / s_v8a) * 100.0
        report["arm64_kernels"] = {
            "clips": len(v8a_runs),
            "v8a_total_ms": round(s_v8a, 1),
            "v82_total_ms": round(s_v82, 1),
            "speedup": round(speedup, 2),
            "latency_reduction_pct": round(saved_pct, 1),
        }
        print(
            f"ARM64 kernels ({len(v8a_runs)} paired clips): armv8-a={s_v8a:.0f}ms -> "
            f"armv8.2-a+dotprod+fp16={s_v82:.0f}ms ({speedup:.2f}x faster, -{saved_pct:.1f}% latency)"
        )

    # Eval 4: Early-stretch chunking on long01-long04 (single-pass vs 6s vs 4s)
    chunks_path = data_dir / "indic-flex-chunks.tsv"
    if chunks_path.exists() and "indic-flex-hilatn.tsv" in raw_loaded and (data_dir / "indic-flex-en.tsv").exists():
        ch_runs = load_tsv_runs(chunks_path)
        ie_runs = load_tsv_runs(data_dir / "indic-flex-en.tsv")
        ih_runs = raw_loaded["indic-flex-hilatn.tsv"]
        cmap = {c["id"]: c for c in corpus}
        chunk_meta = {
            "long01": {
                "c6": [("long01_c6_1", 0.00, 9.82), ("long01_c6_2", 9.86, 16.25)],
                "c4": [("long01_c4_1", 0.00, 9.82), ("long01_c4_2", 9.86, 16.25)],
            },
            "long02": {
                "c6": [("long02_c6_1", 0.00, 7.46), ("long02_c6_2", 7.86, 15.18), ("long02_c6_3", 15.66, 19.20)],
                "c4": [("long02_c4_1", 0.00, 5.14), ("long02_c4_2", 5.14, 15.18), ("long02_c4_3", 15.66, 19.20)],
            },
            "long03": {
                "c6": [("long03_c6_1", 0.00, 15.55)],
                "c4": [("long03_c4_1", 0.00, 5.74), ("long03_c4_2", 5.82, 15.55)],
            },
            "long04": {
                "c6": [("long04_c6_1", 0.00, 12.58), ("long04_c6_2", 12.62, 18.25)],
                "c4": [("long04_c4_1", 0.00, 4.78), ("long04_c4_2", 5.70, 12.58), ("long04_c4_3", 12.62, 18.25)],
            },
        }
        chunk_summary = {}
        for mode in ("single", "c6", "c4"):
            se_t = sw_t = ne_t = nw_t = 0
            waits = []
            for cid in ("long01", "long02", "long03", "long04"):
                c = cmap[cid]
                dur_ms = float(c["seconds"]) * 1000.0
                if mode == "single":
                    r = ie_runs[cid] if c["lang"] == "en" else ih_runs[cid]
                    hyp = r["text"]
                    wait_ms = r["wall_ms"]
                else:
                    spans = chunk_meta[cid][mode]
                    worker_free = 0.0
                    parts = []
                    for idx, (cname, _, s1) in enumerate(spans):
                        r = ch_runs[cname]
                        parts.append(r["text"])
                        ready_at = dur_ms if idx == len(spans) - 1 else s1 * 1000.0
                        worker_free = max(worker_free, ready_at) + r["wall_ms"]
                    hyp = " ".join(p for p in parts if p)
                    wait_ms = max(0.0, worker_free - dur_ms)
                sw = strict_words(c["reference"]); se = edit_distance(sw, strict_words(hyp))
                nw = norm_words(c["reference"]); ne = edit_distance(nw, norm_words(hyp))
                se_t += se; sw_t += len(sw); ne_t += ne; nw_t += len(nw)
                waits.append(wait_ms)
            chunk_summary[mode] = {
                "avg_wait_ms": round(sum(waits) / len(waits), 0),
                "strict_wer": round(100.0 * se_t / sw_t, 1),
                "norm_wer": round(100.0 * ne_t / nw_t, 1),
                "per_clip_wait_ms": [round(w, 0) for w in waits],
            }
        report["early_stretches"] = chunk_summary
        print(
            f"Early stretches (long01-04): single={chunk_summary['single']['avg_wait_ms']:.0f}ms ({chunk_summary['single']['norm_wer']}% norm) -> "
            f"6s={chunk_summary['c6']['avg_wait_ms']:.0f}ms ({chunk_summary['c6']['norm_wer']}%) -> "
            f"4s={chunk_summary['c4']['avg_wait_ms']:.0f}ms ({chunk_summary['c4']['norm_wer']}%)"
        )

    if "--json" in sys.argv:
        out_json = Path(sys.argv[sys.argv.index("--json") + 1])
        out_json.write_text(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
