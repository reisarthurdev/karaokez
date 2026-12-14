# Regras do R8 para o karaokez. As bibliotecas (Compose, Room, WorkManager, Media3, OkHttp,
# kotlinx.serialization, Coil) já trazem as regras delas; aqui ficam só as do próprio app.

# Contrato com o plugin do YouTube, que é carregado em tempo de execução e chama estas classes
# pelo nome (construtores, campos e métodos). Nada aqui pode ser renomeado nem removido.
-keep class com.reisarthurdev.karaokez.ytapi.** { *; }

# ONNX Runtime: a parte nativa (JNI) cria e acessa objetos Java pelo nome.
-keep class ai.onnxruntime.** { *; }
