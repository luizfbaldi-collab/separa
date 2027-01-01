import re, difflib, numpy as np, sentencepiece as sp, soundfile as sf
log = open('saida.txt').read()
t = sp.SentencePieceProcessor(model_file='p/tokenizer.model')
java = [list(map(int, l[4:].split())) for l in log.splitlines() if l.startswith('TOK ')]
ref = [t.encode(l) for l in open('frases.txt').read().splitlines()]
print('tokenizador igual ao oficial:', java == ref)
from scipy.signal import resample_poly
def load(f):
    x, r = sf.read(f, dtype='float32', always_2d=True)
    return resample_poly(x.mean(1), 16000, r).astype('float32')
from faster_whisper import WhisperModel
w = WhisperModel('small', compute_type='int8')
n = lambda s: re.sub(r'[^\w ]', '', s.lower()).split()
texto = open('texto.txt').read()
for f in ['tts_a.wav', 'tts_b.wav', 'vc_ab.wav']:
    h = ' '.join(s.text for s in w.transcribe(load(f), language='pt')[0])
    print(f, 'palavras certas: %.0f%%' % (100 * difflib.SequenceMatcher(None, n(texto), n(h)).ratio()), '|', h)
from speechbrain.inference.speaker import EncoderClassifier
import torch
e = EncoderClassifier.from_hparams('speechbrain/spkrec-ecapa-voxceleb')
def emb(f):
    x = torch.tensor(load(f))[None]
    return torch.nn.functional.normalize(e.encode_batch(x)[0, 0], dim=0)
E = {k: emb(k + '.wav') for k in ['ref_a', 'ref_b', 'tts_a', 'tts_b', 'vc_ab']}
for k in ['tts_a', 'tts_b', 'vc_ab', 'ref_b']:
    print(k, 'parecida com A: %.2f' % float(E[k] @ E['ref_a']), 'com B: %.2f' % float(E[k] @ E['ref_b']))
