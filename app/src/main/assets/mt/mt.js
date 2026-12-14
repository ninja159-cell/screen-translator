// Offline English -> Hindi translator for Screen Translator.
// Runs Mozilla's Bergamot engine (WebAssembly) with Mozilla's en-hi model,
// all from files inside the app. Nothing here uses the network.
// The Android side talks to this page through the "ST" bridge.

var Module = {};
var ST_state = { service: null, model: null, ready: false, error: null };

function stReport(kind, id, payload) {
  try {
    if (kind === 'ready') ST.onReady();
    else if (kind === 'fail') ST.onFail(String(payload));
    else if (kind === 'result') ST.onResult(id, payload);
    else if (kind === 'error') ST.onError(id, String(payload));
  } catch (e) { /* bridge missing */ }
}

var GEMM = {
  'int8_prepare_a': 'int8PrepareAFallback',
  'int8_prepare_b': 'int8PrepareBFallback',
  'int8_prepare_b_from_transposed': 'int8PrepareBFromTransposedFallback',
  'int8_prepare_b_from_quantized_transposed': 'int8PrepareBFromQuantizedTransposedFallback',
  'int8_prepare_bias': 'int8PrepareBiasFallback',
  'int8_multiply_and_add_bias': 'int8MultiplyAndAddBiasFallback',
  'int8_select_columns_of_b': 'int8SelectColumnsOfBFallback'
};

function gemmImports() {
  var out = {};
  Object.keys(GEMM).forEach(function (key) {
    var name = GEMM[key];
    out[key] = function () { return Module['asm'][name].apply(null, arguments); };
  });
  return out;
}

function fetchBytes(name) {
  return fetch(name).then(function (r) {
    if (!r.ok) throw new Error('missing ' + name + ' (' + r.status + ')');
    return r.arrayBuffer();
  });
}

function aligned(buffer, align) {
  var bytes = new Int8Array(buffer);
  var mem = new Module.AlignedMemory(bytes.byteLength, align);
  mem.getByteArrayView().set(bytes);
  return mem;
}

function loadModel() {
  return Promise.all([
    fetchBytes('model.enhi.bin'),
    fetchBytes('lex.enhi.bin'),
    fetchBytes('vocab.enhi.spm')
  ]).then(function (b) {
    var config = [
      'beam-size: 1',
      'normalize: 1.0',
      'word-penalty: 0',
      'cpu-threads: 0',
      'gemm-precision: int8shiftAlphaAll',
      'skip-cost: true',
      'alignment: soft',
      'quiet: true',
      'quiet-translation: true',
      'max-length-break: 128',
      'mini-batch-words: 1024',
      'workspace: 128',
      'max-length-factor: 2.0'
    ].join('\n') + '\n';
    var vocabs = new Module.AlignedMemoryList();
    vocabs.push_back(aligned(b[2], 64));
    ST_state.model = new Module.TranslationModel(config, aligned(b[0], 256), aligned(b[1], 64), vocabs, null);
    ST_state.service = new Module.BlockingService({ cacheSize: 2000 });
    ST_state.ready = true;
    stReport('ready');
  });
}

function boot() {
  Module.instantiateWasm = function (info, accept) {
    var imports = Object.assign({}, info, { 'wasm_gemm': gemmImports() });
    fetchBytes('bergamot-translator-worker.wasm')
      .then(function (bytes) { return WebAssembly.instantiate(bytes, imports); })
      .then(function (r) { accept(r.instance); })
      .catch(function (e) { ST_state.error = e; stReport('fail', 0, 'wasm: ' + e); });
    return {};
  };
  Module.onRuntimeInitialized = function () {
    loadModel().catch(function (e) { ST_state.error = e; stReport('fail', 0, 'model: ' + e); });
  };
  var s = document.createElement('script');
  s.src = 'bergamot-translator-worker.js';
  s.onerror = function () { stReport('fail', 0, 'engine script missing'); };
  document.body.appendChild(s);
}

// Called from Android: id is a number, json is a JSON array of lines.
// Replies with a JSON array of translated lines, same length and order.
function stTranslate(id, json) {
  if (!ST_state.ready) { stReport('error', id, 'not ready'); return; }
  var input = null, options = null, responses = null;
  try {
    var lines = JSON.parse(json);
    input = new Module.VectorString();
    options = new Module.VectorResponseOptions();
    lines.forEach(function (t) {
      input.push_back(String(t));
      options.push_back({ alignment: false, html: false, qualityScores: false });
    });
    responses = ST_state.service.translate(ST_state.model, input, options);
    var out = [];
    for (var i = 0; i < lines.length; i++) out.push(responses.get(i).getTranslatedText());
    stReport('result', id, JSON.stringify(out));
  } catch (e) {
    stReport('error', id, e && e.message ? e.message : e);
  } finally {
    if (input) input.delete();
    if (options) options.delete();
    if (responses) responses.delete();
  }
}

window.addEventListener('load', boot);
