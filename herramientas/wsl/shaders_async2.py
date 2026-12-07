r"""Vulkan: con async_shader_compilation, el hilo de dibujo deja de esperar a los hilos de pipelines al cerrar cada envío.

EndSubmission creaba en el hilo "GPU Commands" los pipelines que seguían en cola y luego esperaba a que los hilos de
fondo terminaran todos: cada grupo de shaders nuevos congelaba el juego 150-200 ms. Con async, un dibujo cuyo pipeline
no está listo se omite (command_processor.cpp, IssueDraw) y el buffer de comandos solo graba pipelines ya creados, así
que no hace falta esperar. Tampoco se retrasa el cierre de envíos por pipelines en curso (IsCreatingPipelines).
    python3 shaders_async2.py /root/mua/rexglue-mua
"""
import os
import sys

RAIZ = sys.argv[1]
PC = os.path.join(RAIZ, "src/graphics/vulkan/pipeline_cache.cpp")


def cambiar(ruta, viejo, nuevo, marca):
    t = open(ruta, encoding="utf-8").read()
    if marca in t:
        print("ya estaba:", marca)
        return
    if t.count(viejo) != 1:
        raise SystemExit(f"{ruta}: el texto aparece {t.count(viejo)} veces: {viejo[:70]!r}")
    open(ruta, "w", encoding="utf-8", newline="\n").write(t.replace(viejo, nuevo))
    print("cambiado:", marca)


cambiar(PC, """    if (startup_loading) {
      creation_request_cond_.notify_one();
    } else {
      // Help worker threads on the processor thread to reduce warm-up latency.""",
        """    if (startup_loading) {
      creation_request_cond_.notify_one();
    } else if (REXCVAR_GET(async_shader_compilation)) {
      // Draws whose pipeline is still being created are skipped, so this submission never uses one:
      // let the threads keep working instead of stopping the GPU thread (and the game) until all are done.
      creation_request_cond_.notify_all();
    } else {
      // Help worker threads on the processor thread to reduce warm-up latency.""",
        "let the threads keep working instead of stopping the GPU thread")

cambiar(PC, """  return startup_loading_ || !creation_queue_.empty() || creation_threads_busy_ != 0;
}""", """  if (REXCVAR_GET(async_shader_compilation)) {
    return startup_loading_;  // background creations are never used by a submission (see EndSubmission)
  }
  return startup_loading_ || !creation_queue_.empty() || creation_threads_busy_ != 0;
}""", "background creations are never used by a submission")
