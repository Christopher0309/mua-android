"""Pipelines nuevos sin tirones: se crean solo en los hilos de fondo (sin el pipeline temporal síncrono).
    python3 shaders_async.py /root/mua/rexglue-mua
"""
import sys
F = sys.argv[1] + "/src/graphics/vulkan/pipeline_cache.cpp"
t = open(F, encoding="utf-8").read()

def cambiar(viejo, nuevo):
    global t
    if nuevo in t:
        print("ya estaba:", nuevo[:50].strip()); return
    assert t.count(viejo) == 1, viejo[:80]
    t = t.replace(viejo, nuevo)

# 1) También los pipelines sin pixel shader (profundidad, sombras) van al fondo; ya no hace falta el shader temporal.
cambiar("""  bool use_async = REXCVAR_GET(async_shader_compilation) && !creation_threads_.empty() &&
                   pixel_shader && placeholder_pixel_shader_ != VK_NULL_HANDLE;""",
"""  // A new pipeline is created only on the creation threads: the draw is skipped until it is ready (as it was with
  // the placeholder, which was never drawn with but was compiled here, on the GPU thread, with the real vertex
  // shader - 100-150 ms hitches on mobile drivers). Pipelines without a pixel shader (depth, shadow maps) too.
  bool use_async = REXCVAR_GET(async_shader_compilation) && !creation_threads_.empty();""")

# 2) Un pipeline pendiente encontrado de nuevo: no crearlo aquí, saltar el dibujo.
cambiar("""    VkPipeline found_pipeline = it->second.pipeline.load(std::memory_order_acquire);
    if (found_pipeline == VK_NULL_HANDLE) {
      PipelineCreationArguments creation_arguments;""",
"""    VkPipeline found_pipeline = it->second.pipeline.load(std::memory_order_acquire);
    if (found_pipeline == VK_NULL_HANDLE &&
        it->second.is_placeholder.load(std::memory_order_acquire)) {
      // Still being created in the background: the caller skips the draw.
      last_pipeline_ = &*it;
      pipeline_out = VK_NULL_HANDLE;
      pipeline_layout_out = nullptr;
      if (pipeline_handle_out) {
        *pipeline_handle_out = &it->second;
      }
      return true;
    }
    if (found_pipeline == VK_NULL_HANDLE) {
      PipelineCreationArguments creation_arguments;""")

# 3) Pipeline nuevo: marcarlo pendiente y encolar el real, sin compilar el temporal.
cambiar("""    creation_arguments_real.priority = async_priority;
    PipelineCreationArguments creation_arguments_placeholder;
    if (TryGetPipelineCreationArgumentsForDescription(description, &pipeline,
                                                      creation_arguments_placeholder, true)) {
      pipeline.second.is_placeholder.store(true, std::memory_order_release);
      if (EnsurePipelineCreated(creation_arguments_placeholder, placeholder_pixel_shader_)) {
        {
          std::lock_guard<std::mutex> lock(creation_request_lock_);
          creation_queue_.push(creation_arguments_real);
        }
        creation_request_cond_.notify_one();
        queued_async_creation = true;
      } else {
        pipeline.second.is_placeholder.store(false, std::memory_order_release);
      }
    }""",
"""    creation_arguments_real.priority = async_priority;
    pipeline.second.is_placeholder.store(true, std::memory_order_release);
    {
      std::lock_guard<std::mutex> lock(creation_request_lock_);
      creation_queue_.push(creation_arguments_real);
    }
    creation_request_cond_.notify_one();
    queued_async_creation = true;""")

# 4) Al final: con la creación en cola, el dibujo se salta (no es un fallo).
cambiar("""  last_pipeline_ = &pipeline;
  pipeline_out = pipeline.second.pipeline.load(std::memory_order_acquire);
  pipeline_layout_out = pipeline.second.pipeline_layout.load(std::memory_order_acquire);
  if (pipeline_handle_out) {
    *pipeline_handle_out = &pipeline.second;
  }
  return pipeline_out != VK_NULL_HANDLE && pipeline_layout_out != nullptr;
}""",
"""  last_pipeline_ = &pipeline;
  pipeline_out = pipeline.second.pipeline.load(std::memory_order_acquire);
  pipeline_layout_out = pipeline.second.pipeline_layout.load(std::memory_order_acquire);
  if (pipeline_handle_out) {
    *pipeline_handle_out = &pipeline.second;
  }
  if (queued_async_creation) {
    return true;  // pending (or already done by a creation thread): the caller checks is_placeholder
  }
  return pipeline_out != VK_NULL_HANDLE && pipeline_layout_out != nullptr;
}""")

open(F, "w", encoding="utf-8", newline="\n").write(t)
print("listo")

# 5) Si la creación en el fondo falla, quitar la marca de pendiente: el siguiente dibujo lo intenta de forma
#    normal (y falla como antes) en vez de saltarse para siempre.
t = open(F, encoding="utf-8").read()
viejo = """      } else {
        creation_arguments.pipeline->second.pipeline.store(VK_NULL_HANDLE,
                                                           std::memory_order_release);
      }"""
nuevo = """      } else {
        creation_arguments.pipeline->second.pipeline.store(VK_NULL_HANDLE,
                                                           std::memory_order_release);
        creation_arguments.pipeline->second.is_placeholder.store(false, std::memory_order_release);
      }"""
if nuevo in t:
    print("ya estaba: fallo")
else:
    assert t.count(viejo) == 2, t.count(viejo)
    t = t.replace(viejo, nuevo)
    open(F, "w", encoding="utf-8", newline="\n").write(t)
    print("fallo: listo")
