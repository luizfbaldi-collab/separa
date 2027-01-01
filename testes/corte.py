import glob, re, sys, difflib, numpy as np, soundfile as sf, torch
from scipy.signal import resample_poly
from faster_whisper import WhisperModel
from speechbrain.inference.speaker import EncoderClassifier
w = WhisperModel('small', compute_type='int8'); L = open('corte.txt').read().splitlines()
E = EncoderClassifier.from_hparams('speechbrain/spkrec-ecapa-voxceleb')
n = lambda s: re.sub(r'[^\w ]', '', s.lower()).split()
def load(f):
    x, r = sf.read(f, dtype='float32', always_2d=True); return resample_poly(x.mean(1), 16000, r).astype('float32')
emb = lambda x: torch.nn.functional.normalize(E.encode_batch(torch.tensor(x)[None])[0, 0], dim=0)
R = {k: emb(load(f'ref_{k}.wav')) for k in 'ab'}
first = last = tot = lost = 0; sim = {'a': [], 'b': []}; bad = []
for f in sorted(glob.glob('w_*.wav')):
    x = load(f); i = int(f[3:5]); t = n(L[i])
    h = n(' '.join(s.text for s in w.transcribe(np.pad(x, 8000), language='pt', condition_on_previous_text=False)[0]))
    m = difflib.SequenceMatcher(None, t, h, autojunk=False); ok = {k for b in m.get_matching_blocks() for k in range(b.a, b.a + b.size)}
    tot += len(t); lost += len(t) - len(ok); first += 0 in ok; last += len(t) - 1 in ok
    if len(t) - len(ok) > 1: bad.append(' '.join(h)[:60])
    sim[f[2]].append(float(emb(x) @ R[f[2]]))
N = len(glob.glob('w_*.wav'))
print('CORTE %-34s palavras perdidas %4.1f%%  primeira ok %d/%d  ultima ok %d/%d  semelhanca A %.2f B %.2f (min %.2f)' % (sys.argv[1], 100 * lost / tot, first, N, last, N, np.mean(sim['a']), np.mean(sim['b']), min(sim['a'] + sim['b'])))
print('RUINS', bad[:6])
