# printscript-service

Servicio de Snippet Searcher que **procesa código PrintScript**: lo valida, lo ejecuta,
lo formatea y lo lintea. Es **stateless**: no guarda nada, recibe todo lo que necesita en
cada request.

No lo consume la UI directamente, sino el `snippet-service`, que le pregunta antes de
guardar un snippet y cada vez que hay que formatearlo, lintearlo o correr sus tests.

Por dentro usa la librería `org.printscript:runner`, publicada en GitHub Packages desde
el repo [printscript](https://github.com/Ingsis-printscript-grupo3/printscript).

## Endpoints

Los cuatro primeros son `POST` con cuerpo JSON, y en los cuatro los campos `language`,
`version` y `content` son obligatorios.

| Path | Campos extra | Qué hace |
| --- | --- | --- |
| `/validations` | — | Dice si el snippet cumple las reglas del lenguaje (US1 a US4) |
| `/executions` | `inputs` | Lo ejecuta y devuelve lo que imprimió (US8, US16) |
| `/lintings` | `rules` | Devuelve las reglas de estilo que no cumple (US5, US14, US15) |
| `/formattings` | `rules` | Devuelve el snippet formateado (US11, US12, US13) |
| `GET /rules?type=` | — | El catálogo de reglas disponibles, para que la UI arme la pantalla de configuración. `type` es `FORMAT` o `LINT`, sin importar mayúsculas |

Las `rules` usan las mismas claves que los archivos de config de PrintScript. Si no vienen,
el linter corre sus reglas predeterminadas y el formatter no aplica ninguna.

### Respuestas

```jsonc
// POST /validations
{ "valid": false, "errors": [ { "message": "Expected ';'.", "line": 2, "column": 1, "endLine": 2, "endColumn": 8 } ] }

// POST /executions   ->  inputs: ["Juan"]
{ "outputs": ["Juan"], "errors": [], "waitingForInput": false, "inputPrompt": null }

// POST /executions   ->  inputs: [] y el snippet hace readInput("Nombre?")
{ "outputs": [], "errors": [ { "message": "Missing input for readInput(\"Nombre?\")", "line": 0, "column": 0, "endLine": 0, "endColumn": 0 } ],
  "waitingForInput": true, "inputPrompt": "Nombre?" }

// POST /lintings
{ "warnings": [ { "message": "Identifier 'my_var' does not match format camel case", "line": 1, "column": 5 } ], "errors": [] }

// POST /formattings
{ "content": "let x: number = 1;", "errors": [] }
```

`errors` son errores del lenguaje: el snippet no lexea, no parsea, no tipa o falla en
ejecución. Traen `line` y `column`, que es lo que la UI necesita para marcar dónde está el problema.
Un `0` significa que ese error no tiene una posición en el fuente.

`waitingForInput` en `true` dice que el snippet paró porque se quedó sin inputs, e `inputPrompt`
es el prompt que estaba pidiendo (puede ser `""`, por eso hay un booleano aparte). La UI pide ese
input y vuelve a correr el snippet desde cero con todos los inputs juntos. El error de falta de
input sigue viniendo en `errors`, así quien no conoce estos campos (el worker de tests) lo ve como
un error y no como un test que pasó o falló.

### Errores

**Un snippet inválido no es un error HTTP.** Si el código está mal, la respuesta es `200`
con los errores adentro. Los códigos de error quedan para problemas del pedido, así quien
llama puede distinguir *"el snippet está mal"* de *"el servicio no anda"*.

| Status | Cuándo | Body |
| --- | --- | --- |
| `200` | El pedido es válido, aunque el snippet esté mal | la respuesta del endpoint |
| `400` | La versión del lenguaje no existe | `{"error": "Unsupported PrintScript version: 9.9"}` |
| `400` | El lenguaje no está soportado | `{"error": "Unsupported language: python"}` |
| `400` | Una regla de `rules` tiene un valor fuera de rango o no permitido | `{"error": "line-breaks-after-println must be 0..2, was 7"}` |
| `400` | Dos reglas de `rules` se contradicen | `{"error": "if-brace-same-line and if-brace-below-line cannot both be true"}` |
| `400` | `GET /rules` con un `type` que no es `FORMAT` ni `LINT` | `{"error": "Tipo de regla inválido: 'FORMATTING'"}` |
| `400` | `GET /rules` sin `type` | el body de error por defecto de Spring (`timestamp`, `status`, `error`, `path`), no `{"error": ...}` |

Lenguaje soportado: `printscript`. Versiones soportadas: `1.0` y `1.1`.

### Historias pendientes

- **US9**: `/executions` devuelve los outputs al final, así que un test no muestra el output a
  medida que se evalúa. El streaming está decidido en ADR-012 (opción C) y pendiente.

La **US10** (ejecución interactiva) se resuelve sin sesión: cuando faltan inputs, `/executions`
avisa con `waitingForInput` y la UI vuelve a correr todo con un input más (ADR-012, opción B).

(US12 y US15, formatear o lintear todos los snippets de un usuario, ya están resueltas con los
workers de Redis que se describen abajo.)

## La cola de Redis

Además de responder por HTTP, el servicio corre **workers** que consumen pedidos de Redis
Streams. Es lo que permite que un administrador cambie sus reglas de formato o de lint y que los
snippets se reprocesen **sin que nadie espere** la respuesta de un request (US12 y US15).

| Cola de pedidos | Cola de resultados | DLQ |
| --- | --- | --- |
| `lint-requests` | `lint-results` | `lint-requests-dlq` |
| `format-requests` | `format-results` | `format-requests-dlq` |
| `test-requests` | `test-results` | `test-requests-dlq` |

El productor de los pedidos es `snippet-service`; este servicio los consume, hace el trabajo y
publica el resultado en la cola de salida, que vuelve a consumir `snippet-service`.

Los tres consumidores usan el mismo **consumer group**, `printscript-workers`. Eso hace que, si
hubiera más de una réplica, cada mensaje lo procese una sola de ellas, y que un mensaje que quedó
a medias porque se cayó el worker pueda reclamarlo otro. Un mensaje que falla repetidamente
termina en su DLQ en vez de reintentarse para siempre.

**La traza de New Relic cruza la cola** (ADR-015). Cada mensaje lleva, además de `payload`, los
campos `traceparent`, `tracestate` y `newrelic`, que el agente da al publicar. El worker procesa
cada mensaje en su propia transacción (`OtherTransaction/RedisStream/<cola>` en APM) y continúa
con ellos la traza de quien lo publicó. Así, los logs del worker llevan el mismo `trace.id` que el
pedido HTTP que llegó a `snippet-service`, y cada log de camino feliz incluye `snippetId` (y
`jobId` o `testId`). Sin el agente, en local o en los tests, esos campos no se escriben y todo
funciona igual. El código está en `streams/TraceContext.kt`.

Los workers se pueden apagar con `REDIS_ENABLED=false`. En los tests eso lo hace el perfil
`test`: `application-test.properties` pone `app.redis.enabled=false`, que es la propiedad que
lee esa variable, y además `management.health.redis.enabled=false`. Hoy solo lo usan
`HealthTest` y `PrintscriptServiceApplicationTests`. Los tests de los controllers que levantan
el contexto entero arrancan los workers contra el Redis que haya en `localhost:6379`, y si no
hay ninguno solo loguean warnings.

## Correrlo

Gradle baja `org.printscript:runner` de GitHub Packages, así que tanto `bootRun` como `check`
necesitan credenciales: las variables `GITHUB_ACTOR` y `GITHUB_TOKEN` (un token con
`read:packages`), o las propiedades `github.user` y `github.token` en `~/.gradle/gradle.properties` (el de tu
usuario, no uno del proyecto, así el token no termina en el repo).

```bash
./gradlew bootRun
```

Levanta en el puerto **8080**. Para ver que está arriba:
`GET http://localhost:8080/actuator/health`.

Necesita un Redis para los workers. Si no tenés uno a mano, levantalo sin ellos:

```bash
REDIS_ENABLED=false ./gradlew bootRun
```

`REDIS_ENABLED=false` solo apaga los workers: el chequeo de salud de Redis sigue activo. Sin
un Redis alcanzable, `/actuator/health` responde **`503`** con `"status": "DOWN"`, aunque el
servicio atienda bien. En ese caso mirá `GET /actuator/health/liveness`, que responde `200` si
la JVM está viva sin mirar Redis. Es el mismo endpoint que usa el `HEALTHCHECK` de la imagen.

### Variables de entorno

| Variable | Default | Para qué |
| --- | --- | --- |
| `REDIS_HOST` | `localhost` | dónde está Redis |
| `REDIS_PORT` | `6379` | — |
| `REDIS_ENABLED` | `true` | en `false` no arranca los workers |
| `NEW_RELIC_LICENSE_KEY` | — | sin esto el agente se apaga solo y loguea un error |
| `NEW_RELIC_APP_NAME` | — | con qué nombre reporta. En el stack es `printscript-service-<ambiente>` |
| `NEW_RELIC_AGENT_ENABLED` | `true` | en `false` el agente no arranca. El compose lo usa así, porque en local no hay license key |

Las `NEW_RELIC_*` solo importan en el contenedor: el agente se engancha con `-javaagent` en el
`ENTRYPOINT` de la imagen, y `./gradlew bootRun` corre sin él.

## Checks

```bash
./gradlew check
```

Corre ktlint, detekt, los tests y el coverage. Es lo mismo que corre el CI en cada PR contra `dev` o `prod`.

- **Coverage:** falla si las líneas o los métodos cubiertos bajan del 80 %. El reporte queda en `build/reports/jacoco/test/html/index.html`.
- **Necesita Docker:** `RedisStreamRunnerTest` levanta un Redis de verdad con Testcontainers, para probar el ack, el reclamo, la DLQ y el `NOGROUP` contra Redis y no contra un fake. Sin Docker corriendo, `check` falla.

## Docker

El build necesita credenciales de GitHub, porque se baja PrintScript de GitHub Packages
y **Packages pide autenticación aunque el paquete sea público**.

```bash
export GITHUB_ACTOR=tu-usuario
export GITHUB_TOKEN=tu-token-con-read:packages

docker build --build-arg GITHUB_ACTOR --build-arg GITHUB_TOKEN -t printscript-service .
docker run -p 8080:8080 printscript-service
```

Pasar los `--build-arg` **sin valor** hace que Docker los tome del entorno, así el token no
queda en el historial de la terminal.

El `Dockerfile` es multi-stage: la etapa que compila tiene el JDK, el código y el token, y
se descarta entera. **La imagen final solo lleva el JRE y el jar**, sin el token ni el
código fuente.

Esa misma etapa de compilación baja el **agente de Java de New Relic** (versión fija y
verificada con `--checksum`) y copia a la imagen final solo el `.jar` del agente y su
`newrelic.yml`. El agente se enciende con `-javaagent` en el `ENTRYPOINT`. **Ninguna credencial
queda en la imagen**: la license key se pasa por variable de entorno al arrancar el contenedor.

La imagen trae un `HEALTHCHECK` contra `/actuator/health/liveness`, que responde si la JVM está
viva sin mirar Redis. Así una caída de Redis no hace que Swarm reinicie el servicio en bucle por
un problema que no es suyo. El `start-period` es de 120 segundos, medido: entre la JVM, el agente
y el contexto de Spring, el arranque toma más de 30 segundos.

## Publicación de la imagen

Cada merge a `dev` o a `prod` construye la imagen y la sube a
`ghcr.io/ingsis-printscript-grupo3/printscript-service` con dos tags:

| Tag | Qué es |
| --- | --- |
| `dev` o `prod` | La última imagen de esa rama. Se pisa en cada merge |
| el hash del commit | Esa imagen exacta. No cambia nunca, sirve para volver atrás |

```bash
docker pull ghcr.io/ingsis-printscript-grupo3/printscript-service:dev
```

## En el sistema entero

El `docker-compose.yml` vive en el repo
[snippet-service](https://github.com/Ingsis-printscript-grupo3/snippet-service) y levanta
nuestros tres servicios juntos con lo que necesitan: las bases de `snippet-service` y de
`permission-service`, Redis para la cola, y el `asset-service` de la cátedra con Azurite como
almacenamiento. Este **no necesita base de datos**, y de los tres es el único cuyo build
necesita credenciales.

Escucha en el `8080`, el puerto por defecto de Spring. El compose lo publica en el `8082`
del host para que los tres servicios no se peleen por el mismo puerto afuera: el `8080` ya
lo usa el `snippet-service` y el `8081` el `permission-service`.

## Decisiones

- Usa **`Engine` directo, no `PrintScriptRunner`**. Esa fachada existe para el TCK y lee
  las variables de entorno reales de la máquina; un servidor no debe usarla.
- **Un `Engine` nuevo por request.** El input es una cola que se vacía y el entorno es de
  esa ejecución: compartir la instancia mezclaría los inputs de dos usuarios simultáneos.
- **El entorno va siempre vacío** (`MapEnvProvider()`), y el request no acepta variables.
  Así un snippet no puede leer los secretos del contenedor con `readEnv`.
- **`errors` hoy trae un solo elemento.** El `Engine` corta en el primer error. Es una
  lista para poder devolver varios más adelante sin romper el contrato.
