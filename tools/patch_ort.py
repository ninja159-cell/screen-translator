# Rewrites the few lambdas in the ONNX Runtime Java sources as anonymous classes,
# because the old dx dexer used here cannot handle lambdas.
import re, sys, pathlib
root = pathlib.Path(sys.argv[1]) / "ai" / "onnxruntime"
def sub(path, old, new):
    p = root / path; s = p.read_text()
    if old not in s: raise SystemExit("not found in %s: %r" % (path, old[:60]))
    p.write_text(s.replace(old, new))
NSC_OPEN = "new NativeSessionCreator() { public long create(long optionsHandle) throws OrtException { return "
sub("OrtSession.java", """            optionsHandle ->
                createSession(
                    OnnxRuntime.ortApiHandle, env.getNativeHandle(), modelPath, optionsHandle)),""",
    "            " + NSC_OPEN + "createSession(OnnxRuntime.ortApiHandle, env.getNativeHandle(), modelPath, optionsHandle); } }),")
sub("OrtSession.java", """            optionsHandle ->
                createSession(
                    OnnxRuntime.ortApiHandle, env.getNativeHandle(), modelArray, optionsHandle)),""",
    "            " + NSC_OPEN + "createSession(OnnxRuntime.ortApiHandle, env.getNativeHandle(), modelArray, optionsHandle); } }),")
sub("OrtSession.java", """            optionsHandle ->
                createSession(
                    OnnxRuntime.ortApiHandle,
                    env.getNativeHandle(),
                    modelBuffer,
                    modelBuffer.position(),
                    modelBuffer.remaining(),
                    optionsHandle)),""",
    "            " + NSC_OPEN + "createSession(OnnxRuntime.ortApiHandle, env.getNativeHandle(), modelBuffer, modelBuffer.position(), modelBuffer.remaining(), optionsHandle); } }),")
sub("TensorInfo.java", """              + Arrays.stream(dimensionNames)
                  .map(
                      a -> {
                        if (a.isEmpty()) {
                          return "\\"\\"";
                        } else {
                          return a;
                        }
                      })
                  .collect(Collectors.joining(","))""",
    """              + joinNames(dimensionNames)""")
s = (root/"TensorInfo.java").read_text()
i = s.rindex("}")
s = s[:i] + """
  private static String joinNames(String[] names) {
    StringBuilder b = new StringBuilder();
    for (int k = 0; k < names.length; k++) {
      if (k > 0) b.append(',');
      b.append(names[k].isEmpty() ? "\\"\\"" : names[k]);
    }
    return b.toString();
  }
}
"""
(root/"TensorInfo.java").write_text(s)
sub("providers/StringConfigProviderOptions.java", """    return options.entrySet().stream()
        .map(e -> e.getKey() + "=" + e.getValue())
        .collect(Collectors.joining(";", "", ";"));""",
    """    StringBuilder b = new StringBuilder();
    for (Map.Entry<String, String> e : options.entrySet()) {
      b.append(e.getKey()).append('=').append(e.getValue()).append(';');
    }
    return b.toString();""")
for f in ("providers/OrtCUDAProviderOptions.java", "providers/OrtTensorRTProviderOptions.java"):
    sub(f, "() -> create(getApiHandle())",
        "new OrtProviderSupplier() { public long get() throws OrtException { return create(getApiHandle()); } }")
print("patched")
