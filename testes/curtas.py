import glob, re, difflib, numpy as np, soundfile as sf
from scipy.signal import resample_poly
from faster_whisper import WhisperModel
w = WhisperModel('medium', compute_type='int8'); L = open('curtas.txt').read().splitlines()
n = lambda s: re.sub(r'[^\w ]', '', s.lower()).strip()
for v in sorted({f.split('_')[1] for f in glob.glob('k_*.wav')}):
    sc, d, bad = [], [], []
    for f in sorted(glob.glob(f'k_{v}_*.wav')):
        x, r = sf.read(f, dtype='float32'); d.append(len(x) / r); i = int(f[-6:-4])
        y = np.pad(resample_poly(x, 2, 3).astype('float32'), 12000)
        h = ' '.join(s.text for s in w.transcribe(y, language='pt', condition_on_previous_text=False)[0])
        q = difflib.SequenceMatcher(None, n(L[i]), n(h)).ratio(); sc.append(q)
        if q < .85: bad.append(L[i] + ' > ' + h.strip())
    print('VAR %-8s acerto %.2f, perfeitas %d de %d, media %.2f s' % (v, np.mean(sc), sum(q > .97 for q in sc), len(sc), np.mean(d)), bad)
