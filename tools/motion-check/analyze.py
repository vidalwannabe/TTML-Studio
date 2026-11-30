"""Lê a diferença entre quadros (saída do ffmpeg signalstats) e aponta animações quebradas.

Uso: analyze.py <arquivo.diff> <video.mp4> <prefixo de saída> "<ms>:<comando> ..."
"""
import re, subprocess, sys

diff_path, video, prefix, marks = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4] if len(sys.argv) > 4 else ""
times, vals = [], []
t = None
for line in open(diff_path):
    m = re.search(r"pts_time:([\d.]+)", line)
    if m: t = float(m.group(1)); continue
    m = re.search(r"YAVG=([\d.]+)", line)
    if m and t is not None: times.append(t); vals.append(float(m.group(1)))
if not vals:
    print("  sem quadros"); sys.exit(0)
THR = 0.35          # quadro com mudança visível
events, cur = [], None
for i, v in enumerate(vals):
    if v > THR:
        if cur is None: cur = [i, i]
        else: cur[1] = i
    elif cur is not None and i - cur[1] > 6:   # 6 quadros parados encerram o evento
        events.append(cur); cur = None
if cur: events.append(cur)
mk = [(int(x.split(":")[0]) / 1000, x.split(":", 1)[1]) for x in marks.split() if ":" in x]
def label(t0):
    near = [c for (mt, c) in mk if mt - 0.6 <= t0 <= mt + 1.2]
    return near[-1] if near else "?"
problems = 0
for n, (a, b) in enumerate(events):
    seg = vals[a:b + 1]
    total = sum(seg)
    big = [v for v in seg if v > THR]
    peak = max(seg)
    share = peak / total if total else 0
    dur = times[b] - times[a]
    flags = []
    if len(big) <= 2 and share > 0.6 and total > 1.5: flags.append("SNAP (trocou de uma vez)")
    elif share > 0.45 and len(big) > 3 and total > 2: flags.append("SALTO (um quadro com %d%% da mudança)" % (share * 100))
    # parada: 4+ quadros quase parados entre partes que mexem
    run, stalled = 0, False
    for v in seg[1:-1]:
        run = run + 1 if v < THR / 4 else 0
        if run >= 4: stalled = True
    if stalled and len(big) > 3: flags.append("PARADA no meio")
    status = "; ".join(flags) if flags else "ok"
    if flags: problems += 1
    print("  %-14s %5.2fs  %3d quadros  %4.0f ms  pico %3d%%  %s" % (label(times[a]), times[a], b - a + 1, dur * 1000, share * 100, status))
    # Folha com os quadros do evento (até 24, igualmente espaçados)
    start, end = max(0, times[a] - 0.05), times[b] + 0.08
    n_frames = min(24, b - a + 3)
    fps = max(1, n_frames / max(0.05, end - start))
    subprocess.run(["ffmpeg", "-v", "error", "-ss", "%.3f" % start, "-t", "%.3f" % (end - start), "-i", video,
                    "-vf", "fps=%.2f,scale=150:-1,tile=8x3" % fps, "-frames:v", "1", "-y", "%s_%02d.png" % (prefix, n)], check=False)
print("  %d evento(s), %d com problema" % (len(events), problems))
