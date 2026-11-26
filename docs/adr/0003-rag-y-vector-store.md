# ADR-0003 — RAG: Spring AI, vector store en memoria y embeddings léxicos

- **Estado:** aceptada

## Contexto
El asistente debe responder solo con contenido de los protocolos oficiales y citarlos (RN-05). El corpus
mínimo son 3 protocolos (7 secciones) y debe poder extenderse. Las pruebas deben ser deterministas y el
LLM mockeable.

## Decisión
- **Framework:** Spring AI 1.0 (`ChatClient` con streaming sobre WebClient → sin bloqueo del event loop).
  Proveedor OpenAI-compatible configurable por `LLM_BASE_URL`/`LLM_MODEL` (OpenAI, Azure OpenAI, etc.).
- **Unidad de recuperación:** una **sección** de protocolo (no el protocolo completo), para que las citas
  sean precisas (`protocolo` + `seccion`). Los protocolos son archivos Markdown en
  `src/main/resources/protocolos/`; agregar uno es agregar un archivo.
- **Vector store:** `SimpleVectorStore` de Spring AI, **en memoria**, cargado al arrancar.
- **Embeddings:** modelo **léxico TF-IDF propio** (`EmbeddingLexico`, implementa `EmbeddingModel` de Spring
  AI) ajustado sobre el corpus, con una dimensión extra que acumula el peso de términos desconocidos.
- **Doble compuerta de relevancia:** similitud coseno ≥ 0.20 **y** cobertura del peso IDF de la pregunta
  ≥ 0.50. Umbrales calibrados con las consultas del enunciado y configurables por variable de entorno.

## Alternativas consideradas
| Opción | Por qué no (por ahora) |
|---|---|
| pgvector | Acopla el asistente a la BD de triage o exige otra BD; innecesario para decenas de secciones |
| Azure AI Search / Redis vector | Infraestructura adicional sin beneficio a este volumen |
| Embeddings del proveedor (text-embedding-3) | Mejor recall semántico (sinónimos: "niño"↔"pediátrica"), pero agrega dependencia de red en la recuperación, costo, y vuelve no deterministas los tests y la detección de "sin protocolo" |

## Consecuencias
- Recuperación instantánea, sin red, determinista y probada en tests unitarios.
- **Limitación conocida:** al ser léxico, preguntas con sinónimos ausentes del corpus pueden no recuperar
  nada → el sistema responde "no existe protocolo" (falla segura, nunca inventa).
- Evolución: con un corpus grande se cambia el `EmbeddingModel` por uno remoto y el `VectorStore` por
  pgvector/Azure AI Search sin tocar `RecuperadorProtocolos` ni el flujo anti-alucinación. Los umbrales
  deben recalibrarse con un set de evaluación.
- La recuperación también funciona con el LLM caído (habilita el modo degradado útil, ADR-0004).
