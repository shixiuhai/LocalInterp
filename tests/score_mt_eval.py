#!/usr/bin/env python3
"""Scores mt_eval.log against tests/mt_eval_corpus.tsv with chrF (char n-gram F, n=1..6, beta=2).
Usage: python3 tests/score_mt_eval.py corpus.tsv mt_eval.log [--out report.md]"""
import sys, math, os
from collections import defaultdict, Counter

def read_corpus(path):
    refs = defaultdict(dict)
    for line in open(path, encoding='utf-8'):
        if not line.strip() or line.startswith('#'):
            continue
        p = line.rstrip('\n').split('\t')
        if len(p) >= 3:
            refs[p[0]][p[1]] = p[2]
    return refs

def norm(s):
    return ''.join(ch.lower() for ch in s if ch.isalnum() or ('\u4e00' <= ch <= '\u9fff') or ('\u3040' <= ch <= '\u30ff') or ('\u0400' <= ch <= '\u04ff'))

def ngrams(s, n):
    return Counter(s[i:i+n] for i in range(max(0, len(s)-n+1)))

def chrf(ref, hyp, maxn=6, beta=2.0):
    r, h = norm(ref), norm(hyp)
    if not r or not h:
        return 0.0
    prec = rec = 0.0
    cnt = 0
    for n in range(1, maxn+1):
        rg, hg = ngrams(r, n), ngrams(h, n)
        if not rg and not hg:
            continue
        match = sum(min(rg[k], hg[k]) for k in rg)
        pr = match / max(1, sum(hg.values()))
        rc = match / max(1, sum(rg.values()))
        prec += pr
        rec += rc
        cnt += 1
    if cnt == 0:
        return 0.0
    prec /= cnt
    rec /= cnt
    if prec + rec == 0:
        return 0.0
    b2 = beta * beta
    return 100.0 * (1 + b2) * prec * rec / (b2 * prec + rec)

def main():
    corpus = sys.argv[1] if len(sys.argv) > 1 else 'tests/mt_eval_corpus.tsv'
    log = sys.argv[2] if len(sys.argv) > 2 else '/tmp/mt_eval.log'
    out = None
    if '--out' in sys.argv:
        out = sys.argv[sys.argv.index('--out') + 1]
    refs = read_corpus(corpus)
    pairs = defaultdict(list)
    rows = []
    for line in open(log, encoding='utf-8'):
        if line.startswith('#') or not line.strip():
            continue
        p = line.rstrip('\n').split('\t')
        if len(p) < 5:
            continue
        id_, src, tgt, inp, hyp = p[0], p[1], p[2], p[3], p[4]
        ref = refs.get(id_, {}).get(tgt, '')
        sc = chrf(ref, hyp)
        pairs[(src, tgt)].append(sc)
        rows.append((id_, src, tgt, hyp, ref, sc))
    pairs_avg = sorted(((sum(v)/len(v), k) for k, v in pairs.items()), key=lambda x: x[0])
    md = []
    md.append('# MT matrix evaluation (chrF, 0-100)\n')
    md.append('| pair | avg chrF | n |\n|---|---:|---:|')
    for a, k in pairs_avg:
        md.append(f'| {k[0]}→{k[1]} | {a:.1f} | {len(pairs[k])} |')
    md.append('')
    md.append('## Worst 20 translations\n')
    md.append('| pair | ref | hyp | chrF |\n|---|---|---|---:|')
    for id_, src, tgt, hyp, ref, sc in sorted(rows, key=lambda r: r[5])[:20]:
        md.append(f'| {src}→{tgt} | {ref} | {hyp} | {sc:.1f} |')
    md.append('')
    md.append('## Per target language average\n')
    by_tgt = defaultdict(list)
    for sc, k in pairs_avg:
        by_tgt[k[1]].append(sc)
    md.append('| target | avg chrF |\n|---|---:|')
    for t in sorted(by_tgt):
        md.append(f'| {t} | {sum(by_tgt[t])/len(by_tgt[t]):.1f} |')
    text = '\n'.join(md) + '\n'
    if out:
        open(out, 'w').write(text)
    print(text)

if __name__ == '__main__':
    main()
