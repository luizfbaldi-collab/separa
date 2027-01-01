"""Pico de memoria ao abrir e ao rodar cada modelo, com varias opcoes. Cada caso em um processo."""
import sys, json, subprocess
def rss(k):
    return int([l for l in open('/proc/self/status') if l.startswith(k)][0].split()[1]) // 1024
if len(sys.argv) > 1:
    import onnxruntime as o, numpy as np, time
    c = json.loads(sys.argv[1]); s = o.SessionOptions(); s.intra_op_num_threads = 4
    s.graph_optimization_level = o.GraphOptimizationLevel.__members__[c.get('opt', 'ORT_ENABLE_ALL')]
    s.enable_cpu_mem_arena = c.get('arena', False); s.enable_mem_pattern = c.get('pat', False)
    for k, v in c.get('cfg', {}).items(): s.add_session_config_entry(k, v)
    m = o.InferenceSession(c['f'], s, providers=['CPUExecutionProvider']); a = (rss('VmRSS'), rss('VmHWM'))
    if c.get('io'): print('   IO', [(i.name, i.shape) for i in m.get_inputs()], [(i.name, i.shape) for i in m.get_outputs()])
    F = {i.name: np.random.randn(*i.shape).astype('float32') * .05 for i in m.get_inputs()}
    t = time.time(); m.run(None, F); t1 = time.time() - t; m.run(None, F)
    print('PY', {k: v for k, v in c.items() if k != 'io'}, 'aberto %d (pico %d)' % a, 'pico final', rss('VmHWM'), 'MB, %.1f s' % t1)
else:
    L = []
    for f in sys.stdin.read().split():
        L.append(dict(f=f, io=1))
    f = 's/d4.onnx'
    L += [dict(f=f, arena=True, pat=True), dict(f=f, opt='ORT_DISABLE_ALL'), dict(f=f, opt='ORT_ENABLE_BASIC'), dict(f=f, opt='ORT_ENABLE_EXTENDED'), dict(f=f, cfg={'session.disable_prepacking': '1'})]
    for c in L:
        r = subprocess.run([sys.executable, 'mem.py', json.dumps(c)], capture_output=True, text=True)
        print(r.stdout.strip() or 'FALHOU %s %s' % (c, r.stderr[-300:]), flush=True)
