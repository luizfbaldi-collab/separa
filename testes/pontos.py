import glob, re, difflib, numpy as np, soundfile as sf
from scipy.signal import resample_poly
from faster_whisper import WhisperModel
w = WhisperModel('small', compute_type='int8'); L = open('pontos.txt').read().splitlines()
n = lambda s: re.sub(r'[^\w ]', '', s.lower()).split()
def f0(x):
    o = []
    for i in range(0, len(x) - 1024, 160):
        q = x[i:i + 1024] - x[i:i + 1024].mean(); e = np.sqrt((q ** 2).mean())
        if e < .02: o.append(np.nan); continue
        c = np.correlate(q, q, 'full')[1023:]; k = 45 + np.argmax(c[45:220]); o.append(16000 / k if c[k] > .5 * c[0] else np.nan)
    return np.array(o)
for v in sorted({f.split('_')[1] for f in glob.glob('z_*.wav')}):
    acc = []; D = {}
    for f in sorted(glob.glob(f'z_{v}_*.wav')):
        x, r = sf.read(f, dtype='float32'); x = resample_poly(x, 2, 3).astype('float32'); i = int(f[-6:-4])
        h = [q for s in w.transcribe(x, language='pt', word_timestamps=True)[0] for q in s.words]
        acc.append(difflib.SequenceMatcher(None, n(L[i]), n(' '.join(q.word for q in h))).ratio())
        p = f0(x); g = p[~np.isnan(p)]; u = len(g)
        e = np.array([np.abs(x[k:k + 160]).max() for k in range(0, len(x) - 160, 160)]); z = e < .03 * e.max(); gaps = []; c = 0
        for q in z[np.argmax(~z):len(z) - np.argmax(~z[::-1])]:
            c = c + 1 if q else (gaps.append(c * 10) if c >= 12 else None) or 0
        D[f[-7:-4]] = (np.median(g[-25:]) / np.median(g[:max(1, u - 50)]), np.sqrt((x ** 2).mean()), gaps, ''.join(q.word for q in h))
    for s in 'ab':
        for i in range(10): print('PONTO', v, s, L[i][:34].ljust(34), L[i][-1], 'fim/corpo %.2f' % D[f'{s}{i:02d}'][0], 'pausas ms', D[f'{s}{i:02d}'][2], '|', D[f'{s}{i:02d}'][3])
    print('PONTO', v, 'palavras certas %.2f' % np.mean(acc))
