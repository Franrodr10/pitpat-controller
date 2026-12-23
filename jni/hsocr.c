// Puente JNI con ONNX Runtime: detecta y lee líneas de texto de una captura ARGB.
// El preprocesado sigue el de PaddleOCR (PP-OCRv5), con el que se entrenaron los modelos.
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "onnxruntime_c_api.h"

#define HAND_API 17

typedef struct {
    const OrtApi *api;
    OrtEnv *env;
    OrtSessionOptions *options;
    OrtMemoryInfo *memory;
    OrtSession *det;
    OrtSession *rec;
} Engine;

static char last_error[256];

static void set_error(const char *text) {
    size_t i = 0;
    while (text && text[i] && i < sizeof(last_error) - 1) {
        // Solo ASCII: NewStringUTF aborta con UTF-8 no válido
        last_error[i] = (text[i] >= 32 && text[i] < 127) ? text[i] : ' ';
        i++;
    }
    last_error[i] = 0;
}

static int failed(const OrtApi *api, OrtStatus *status) {
    if (!status) return 0;
    set_error(api->GetErrorMessage(status));
    api->ReleaseStatus(status);
    return 1;
}

static void release(Engine *e) {
    if (!e) return;
    if (e->det) e->api->ReleaseSession(e->det);
    if (e->rec) e->api->ReleaseSession(e->rec);
    if (e->memory) e->api->ReleaseMemoryInfo(e->memory);
    if (e->options) e->api->ReleaseSessionOptions(e->options);
    if (e->env) e->api->ReleaseEnv(e->env);
    free(e);
}

static int open_session(JNIEnv *env, Engine *e, jbyteArray model, OrtSession **out) {
    jsize size = (*env)->GetArrayLength(env, model);
    jbyte *bytes = (*env)->GetByteArrayElements(env, model, 0);
    if (!bytes) {
        set_error("sin memoria para el modelo");
        return 0;
    }
    OrtStatus *status = e->api->CreateSessionFromArray(e->env, bytes, (size_t)size, e->options, out);
    (*env)->ReleaseByteArrayElements(env, model, bytes, JNI_ABORT);
    return !failed(e->api, status);
}

JNIEXPORT jlong JNICALL Java_com_tabernatracker_app_ocr_NativeOcr_create(JNIEnv *env, jclass cls, jbyteArray det, jbyteArray rec, jint threads) {
    const OrtApi *api = OrtGetApiBase()->GetApi(HAND_API);
    if (!api) {
        set_error("version de ONNX Runtime no compatible");
        return 0;
    }
    Engine *e = (Engine *)calloc(1, sizeof(Engine));
    if (!e) return 0;
    e->api = api;
    if (failed(api, api->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "hsocr", &e->env)) ||
        failed(api, api->CreateSessionOptions(&e->options)) ||
        failed(api, api->SetIntraOpNumThreads(e->options, threads)) ||
        failed(api, api->SetInterOpNumThreads(e->options, 1)) ||
        failed(api, api->SetSessionGraphOptimizationLevel(e->options, ORT_ENABLE_ALL)) ||
        // Sin espera activa entre lecturas: ahorra batería
        failed(api, api->AddSessionConfigEntry(e->options, "session.intra_op.allow_spinning", "0")) ||
        failed(api, api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &e->memory)) ||
        !open_session(env, e, det, &e->det) || !open_session(env, e, rec, &e->rec)) {
        release(e);
        return 0;
    }
    return (jlong)(intptr_t)e;
}

JNIEXPORT void JNICALL Java_com_tabernatracker_app_ocr_NativeOcr_destroy(JNIEnv *env, jclass cls, jlong handle) {
    release((Engine *)(intptr_t)handle);
}

JNIEXPORT jstring JNICALL Java_com_tabernatracker_app_ocr_NativeOcr_lastError(JNIEnv *env, jclass cls) {
    return (*env)->NewStringUTF(env, last_error);
}

typedef struct {
    const int32_t *px;
    int w, h, stride;
} Image;

// Muestra bilineal en b, g, r (0..255), con los bordes fijados
static inline void sample(const Image *im, float x, float y, float *bgr) {
    float mx = (float)(im->w - 1), my = (float)(im->h - 1);
    if (!(x > 0)) x = 0;
    if (x > mx) x = mx;
    if (!(y > 0)) y = 0;
    if (y > my) y = my;
    int x0 = (int)x, y0 = (int)y;
    int x1 = x0 + 1 < im->w ? x0 + 1 : x0;
    int y1 = y0 + 1 < im->h ? y0 + 1 : y0;
    float ax = x - (float)x0, ay = y - (float)y0;
    const int32_t *r0 = im->px + (size_t)y0 * im->stride;
    const int32_t *r1 = im->px + (size_t)y1 * im->stride;
    uint32_t p00 = (uint32_t)r0[x0], p01 = (uint32_t)r0[x1], p10 = (uint32_t)r1[x0], p11 = (uint32_t)r1[x1];
    float w00 = (1 - ax) * (1 - ay), w01 = ax * (1 - ay), w10 = (1 - ax) * ay, w11 = ax * ay;
    for (int c = 0; c < 3; c++) {
        int s = c * 8;
        bgr[c] = (float)((p00 >> s) & 255) * w00 + (float)((p01 >> s) & 255) * w01 +
                 (float)((p10 >> s) & 255) * w10 + (float)((p11 >> s) & 255) * w11;
    }
}

// Ejecuta una sesión; devuelve la salida (hay que liberarla) o 0
static OrtValue *run(Engine *e, OrtSession *session, float *input, size_t count, const int64_t *shape) {
    const OrtApi *api = e->api;
    OrtValue *in = 0, *out = 0;
    if (failed(api, api->CreateTensorWithDataAsOrtValue(e->memory, input, count * sizeof(float), shape, 4,
                                                        ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in))) return 0;
    const char *in_names[1] = {"x"};
    const char *out_names[1] = {"fetch_name_0"};
    const OrtValue *inputs[1];
    inputs[0] = in;
    OrtStatus *status = api->Run(session, 0, in_names, inputs, 1, out_names, 1, &out);
    api->ReleaseValue(in);
    if (failed(api, status)) return 0;
    return out;
}

static int output_shape(Engine *e, OrtValue *value, int64_t *dims, size_t want) {
    const OrtApi *api = e->api;
    OrtTensorTypeAndShapeInfo *info = 0;
    size_t n = 0;
    if (failed(api, api->GetTensorTypeAndShape(value, &info))) return 0;
    int ok = !failed(api, api->GetDimensionsCount(info, &n)) && n == want && !failed(api, api->GetDimensions(info, dims, want));
    api->ReleaseTensorTypeAndShapeInfo(info);
    return ok;
}

static int valid_image(JNIEnv *env, jintArray pixels, int w, int h, int stride) {
    if (w < 2 || h < 2 || stride < w) return 0;
    return (int64_t)(*env)->GetArrayLength(env, pixels) >= (int64_t)stride * (h - 1) + w;
}

// Mapa de probabilidad de texto de tw × th
JNIEXPORT jfloatArray JNICALL Java_com_tabernatracker_app_ocr_NativeOcr_detect(JNIEnv *env, jclass cls, jlong handle, jintArray pixels,
                                                                              jint w, jint h, jint stride, jint tw, jint th) {
    Engine *e = (Engine *)(intptr_t)handle;
    if (!e || !valid_image(env, pixels, w, h, stride)) return 0;
    size_t plane = (size_t)tw * th;
    float *input = (float *)malloc(plane * 3 * sizeof(float));
    if (!input) return 0;
    jint *px = (*env)->GetIntArrayElements(env, pixels, 0);
    if (!px) {
        free(input);
        return 0;
    }
    Image im = {px, w, h, stride};
    float sx = (float)w / tw, sy = (float)h / th;
    for (int y = 0; y < th; y++) {
        float src_y = ((float)y + 0.5f) * sy - 0.5f;
        for (int x = 0; x < tw; x++) {
            float bgr[3];
            sample(&im, ((float)x + 0.5f) * sx - 0.5f, src_y, bgr);
            size_t i = (size_t)y * tw + x;
            input[i] = (bgr[0] / 255.0f - 0.485f) / 0.229f;
            input[plane + i] = (bgr[1] / 255.0f - 0.456f) / 0.224f;
            input[2 * plane + i] = (bgr[2] / 255.0f - 0.406f) / 0.225f;
        }
    }
    (*env)->ReleaseIntArrayElements(env, pixels, px, JNI_ABORT);
    int64_t shape[4] = {1, 3, th, tw};
    OrtValue *out = run(e, e->det, input, plane * 3, shape);
    free(input);
    if (!out) return 0;
    jfloatArray result = 0;
    int64_t dims[4];
    float *data = 0;
    if (output_shape(e, out, dims, 4) && dims[2] == th && dims[3] == tw &&
        !failed(e->api, e->api->GetTensorMutableData(out, (void **)&data))) {
        result = (*env)->NewFloatArray(env, (jsize)plane);
        if (result) (*env)->SetFloatArrayRegion(env, result, 0, (jsize)plane, data);
    }
    e->api->ReleaseValue(out);
    return result;
}

#define LINE 48

// Lee n líneas. quads: 8 valores por línea (x0,y0..x3,y3), resized: ancho útil de cada una dentro de width.
// allowed[c] = 0 descarta un carácter. Devuelve {pasos, (índice, probabilidad)...}.
JNIEXPORT jfloatArray JNICALL Java_com_tabernatracker_app_ocr_NativeOcr_recognize(JNIEnv *env, jclass cls, jlong handle, jintArray pixels,
                                                                                 jint w, jint h, jint stride, jfloatArray quads,
                                                                                 jintArray resized, jint n, jint width, jbyteArray allowed) {
    Engine *e = (Engine *)(intptr_t)handle;
    if (!e || n <= 0 || width <= 0 || !valid_image(env, pixels, w, h, stride)) return 0;
    if ((*env)->GetArrayLength(env, quads) < n * 8 || (*env)->GetArrayLength(env, resized) < n) return 0;
    size_t plane = (size_t)LINE * width;
    size_t total = plane * 3 * (size_t)n;
    float *input = (float *)calloc(total, sizeof(float));
    if (!input) return 0;
    jint *px = (*env)->GetIntArrayElements(env, pixels, 0);
    jfloat *q = (*env)->GetFloatArrayElements(env, quads, 0);
    jint *rw = (*env)->GetIntArrayElements(env, resized, 0);
    if (px && q && rw) {
        Image im = {px, w, h, stride};
        for (int k = 0; k < n; k++) {
            const float *b = q + k * 8;
            float *into = input + plane * 3 * (size_t)k;
            int use = rw[k] < width ? rw[k] : width;
            float ux = (b[2] - b[0]) / (float)use, uy = (b[3] - b[1]) / (float)use;
            float vx = (b[6] - b[0]) / LINE, vy = (b[7] - b[1]) / LINE;
            for (int ty = 0; ty < LINE; ty++) {
                float cy = (float)ty + 0.5f;
                for (int tx = 0; tx < use; tx++) {
                    float cx = (float)tx + 0.5f, bgr[3];
                    sample(&im, b[0] + cx * ux + cy * vx - 0.5f, b[1] + cx * uy + cy * vy - 0.5f, bgr);
                    size_t i = (size_t)ty * width + tx;
                    into[i] = bgr[0] / 127.5f - 1.0f;
                    into[plane + i] = bgr[1] / 127.5f - 1.0f;
                    into[2 * plane + i] = bgr[2] / 127.5f - 1.0f;
                }
            }
        }
    }
    int ready = px && q && rw;
    if (rw) (*env)->ReleaseIntArrayElements(env, resized, rw, JNI_ABORT);
    if (q) (*env)->ReleaseFloatArrayElements(env, quads, q, JNI_ABORT);
    if (px) (*env)->ReleaseIntArrayElements(env, pixels, px, JNI_ABORT);
    if (!ready) {
        free(input);
        return 0;
    }
    int64_t shape[4] = {n, 3, LINE, width};
    OrtValue *out = run(e, e->rec, input, total, shape);
    free(input);
    if (!out) return 0;
    jfloatArray result = 0;
    int64_t dims[3];
    float *data = 0;
    jsize allow_count = (*env)->GetArrayLength(env, allowed);
    if (output_shape(e, out, dims, 3) && dims[0] == n && dims[2] <= allow_count &&
        !failed(e->api, e->api->GetTensorMutableData(out, (void **)&data))) {
        int steps = (int)dims[1], classes = (int)dims[2];
        size_t size = 1 + (size_t)n * steps * 2;
        float *buffer = (float *)malloc(size * sizeof(float));
        jbyte *ok = (*env)->GetByteArrayElements(env, allowed, 0);
        if (buffer && ok) {
            buffer[0] = (float)steps;
            for (int t = 0; t < n * steps; t++) {
                const float *row = data + (size_t)t * classes;
                int best = 0;
                for (int c = 1; c < classes; c++)
                    if (ok[c] && row[c] > row[best]) best = c;
                buffer[1 + 2 * t] = (float)best;
                buffer[2 + 2 * t] = row[best];
            }
            result = (*env)->NewFloatArray(env, (jsize)size);
            if (result) (*env)->SetFloatArrayRegion(env, result, 0, (jsize)size, buffer);
        }
        if (ok) (*env)->ReleaseByteArrayElements(env, allowed, ok, JNI_ABORT);
        free(buffer);
    }
    e->api->ReleaseValue(out);
    return result;
}

// ---------------------------------------------------------------------------------------------------------------------
// Buscador de dibujos: dónde aparece en la pantalla el dibujo de cada carta (correlación normalizada con máscara).
//
// Cada plantilla es el dibujo de una carta con un giro dado, en side × side puntos de 4 valores (b, g, r, 0): así se suman los
// tres colores a la vez. Hay dos tamaños: con el pequeño se busca por toda la zona y con el grande, que se guarda empaquetado
// en un entero por punto porque se usa poco, se confirma. La máscara de cada giro va en bandas de izquierda a derecha, porque en la mano cada
// carta tapa la parte derecha de la anterior: con las sumas de cada banda sale la nota de la banda izquierda sola, de las
// dos primeras y de las tres, sin repetir cuentas.

typedef float v4 __attribute__((vector_size(16), aligned(4)));
#define ART_SIDE 36
#define ART_HALF (ART_SIDE / 2)
#define ART_BANDS 4
#define ART_ROW (ART_BANDS + 1)
#define ART_SPAN(side) ((side) * ART_ROW)
// Al final de cada plantilla, por banda: suma y suma de cuadrados
#define ART_SIZE(side) ((side) * (side) * 4 + ART_BANDS * 8)

// Reduce una zona de la pantalla promediando: cada punto del resultado cubre step × step píxeles. Fuera de la pantalla, 0.
static void shrink(const Image *im, float x0, float y0, float step, int rw, int rh, v4 *out) {
    int n = (int)__builtin_ceilf(step);
    if (n < 1) n = 1;
    if (n > 6) n = 6;
    float inv = 1.0f / (float)(n * n), d = step / (float)n;
    for (int y = 0; y < rh; y++) for (int x = 0; x < rw; x++) {
        int b = 0, g = 0, r = 0;
        for (int j = 0; j < n; j++) {
            float fy = y0 + (float)y * step + ((float)j + 0.5f) * d;
            if (fy < 0 || fy >= (float)im->h) continue;
            const int32_t *row = im->px + (size_t)(int)fy * im->stride;
            for (int i = 0; i < n; i++) {
                float fx = x0 + (float)x * step + ((float)i + 0.5f) * d;
                if (fx < 0 || fx >= (float)im->w) continue;
                uint32_t p = (uint32_t)row[(int)fx];
                b += p & 255;
                g += (p >> 8) & 255;
                r += (p >> 16) & 255;
            }
        }
        v4 v = {(float)b * inv, (float)g * inv, (float)r * inv, 0};
        out[(size_t)y * rw + x] = v;
    }
}

typedef struct {
    // sum y square: acumulados por fila, con una columna más
    const v4 *px, *sum, *square;
    int w, h, side;
} Field;

static int prepare(Field *f, v4 *px, int w, int h, int side) {
    size_t line = (size_t)w + 1;
    v4 *sums = (v4 *)calloc(2 * line * h, sizeof(v4));
    if (!sums) return 0;
    v4 *squares = sums + line * h;
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        v4 v = px[(size_t)y * w + x];
        sums[(size_t)y * line + x + 1] = sums[(size_t)y * line + x] + v;
        squares[(size_t)y * line + x + 1] = squares[(size_t)y * line + x] + v * v;
    }
    f->px = px;
    f->sum = sums;
    f->square = squares;
    f->w = w;
    f->h = h;
    f->side = side;
    return 1;
}

typedef struct {
    v4 sum[ART_BANDS], square[ART_BANDS];
} Patch;

static void measure(const Field *f, const int32_t *span, int x, int y, Patch *p) {
    memset(p, 0, sizeof(*p));
    for (int j = 0; j < f->side; j++) {
        const int32_t *s = span + j * ART_ROW;
        if (s[0] == s[ART_BANDS]) continue;
        const v4 *a = f->sum + (size_t)(y + j) * (f->w + 1) + x;
        const v4 *b = f->square + (size_t)(y + j) * (f->w + 1) + x;
        for (int k = 0; k < ART_BANDS; k++) {
            p->sum[k] += a[s[k + 1]] - a[s[k]];
            p->square[k] += b[s[k + 1]] - b[s[k]];
        }
    }
}

// Nota (de -1 a 1) con la primera banda, con las dos primeras, etc.
static void rate(const Field *f, const int32_t *span, const float *points, const v4 *art, const Patch *p, int x, int y, float *score) {
    v4 cross[ART_BANDS];
    memset(cross, 0, sizeof(cross));
    const v4 *t = art, *q = f->px + (size_t)y * f->w + x;
    for (int j = 0; j < f->side; j++, t += f->side, q += f->w) {
        const int32_t *s = span + j * ART_ROW;
        for (int k = 0; k < ART_BANDS; k++) {
            int i = s[k], end = s[k + 1];
            v4 a = {0}, b = {0}, c = {0}, d = {0};
            for (; i + 3 < end; i += 4) {
                a += t[i] * q[i];
                b += t[i + 1] * q[i + 1];
                c += t[i + 2] * q[i + 2];
                d += t[i + 3] * q[i + 3];
            }
            for (; i < end; i++) a += t[i] * q[i];
            cross[k] += (a + b) + (c + d);
        }
    }
    const v4 *stats = art + f->side * f->side;
    v4 tp = {0}, ts = {0}, tq = {0}, ps = {0}, pq = {0};
    float n = 0;
    for (int k = 0; k < ART_BANDS; k++) {
        n += points[k];
        tp += cross[k];
        ts += stats[k * 2];
        tq += stats[k * 2 + 1];
        ps += p->sum[k];
        pq += p->square[k];
        float inv = 1.0f / n;
        v4 num = tp - ts * ps * inv, vt = tq - ts * ts * inv, vp = pq - ps * ps * inv;
        float nn = num[0] + num[1] + num[2], a = vt[0] + vt[1] + vt[2], b = vp[0] + vp[1] + vp[2];
        // Una zona lisa no se parece a nada: se le pone un suelo a la variación
        float least = n * 180.0f;
        if (a < least) a = least;
        if (b < least) b = least;
        score[k] = nn / __builtin_sqrtf(a * b);
    }
}

// Cuánto pasa (o le falta) de lo que se exige a cada banda; manda la mejor
static inline float overall(const float *score, const float *need) {
    float best = -2;
    for (int k = 0; k < ART_BANDS; k++) {
        float v = score[k] - need[k];
        if (v > best) best = v;
    }
    return best;
}

#define ART_HITS 6
#define ART_OUT (4 + ART_BANDS)

static void unpack(const int32_t *pack, const int32_t *span, v4 *art) {
    v4 *stats = art + ART_SIDE * ART_SIDE;
    memset(stats, 0, ART_BANDS * 2 * sizeof(v4));
    for (int j = 0; j < ART_SIDE; j++) for (int k = 0; k < ART_BANDS; k++)
        for (int i = span[j * ART_ROW + k]; i < span[j * ART_ROW + k + 1]; i++) {
            uint32_t p = (uint32_t)pack[j * ART_SIDE + i];
            v4 v = {(float)(p & 255), (float)((p >> 8) & 255), (float)((p >> 16) & 255), 0};
            art[j * ART_SIDE + i] = v;
            stats[k * 2] += v;
            stats[k * 2 + 1] += v * v;
        }
}

static void count_points(const int32_t *spans, int angles, int side, float *points) {
    for (int a = 0; a < angles; a++) for (int j = 0; j < side; j++) for (int k = 0; k < ART_BANDS; k++) {
        const int32_t *s = spans + a * ART_SPAN(side) + j * ART_ROW;
        points[a * ART_BANDS + k] += (float)(s[k + 1] - s[k]);
    }
}

// Devuelve {carta, giro, x, y, notas de cada banda} por cada sitio. x, y: esquina de la plantilla grande en la zona reducida.
// packs: plantillas grandes empaquetadas (0xRRGGBB); arts: las pequeñas. En spans van todos los giros del tamaño grande y luego los del pequeño.
JNIEXPORT jfloatArray JNICALL Java_com_tabernatracker_app_ocr_NativeOcr_findArt(JNIEnv *env, jclass cls, jintArray pixels, jint w, jint h, jint stride,
        jfloat x0, jfloat y0, jfloat step, jint rw, jint rh, jobjectArray packs, jobjectArray arts, jintArray spans, jint firstAngle, jint lastAngle, jfloatArray needed, jfloat slack) {
    if ((*env)->GetArrayLength(env, packs) != (*env)->GetArrayLength(env, arts) || !valid_image(env, pixels, w, h, stride) || rw < ART_SIDE || rh < ART_SIDE || (int64_t)rw * rh > 400000) return 0;
    jsize cards = (*env)->GetArrayLength(env, arts);
    int angles = (int)((*env)->GetArrayLength(env, spans) / (ART_SPAN(ART_SIDE) + ART_SPAN(ART_HALF)));
    if (firstAngle < 0 || lastAngle >= angles || firstAngle > lastAngle || (*env)->GetArrayLength(env, needed) < ART_BANDS) return 0;
    float need[ART_BANDS];
    (*env)->GetFloatArrayRegion(env, needed, 0, ART_BANDS, need);
    int hw = rw / 2, hh = rh / 2;
    int gx = hw - ART_HALF + 1, gy = hh - ART_HALF + 1, ga = (lastAngle - firstAngle) / 2 + 1;
    size_t cells = (size_t)gx * gy;
    v4 *large = (v4 *)malloc((size_t)rw * rh * sizeof(v4)), *small = (v4 *)malloc((size_t)hw * hh * sizeof(v4));
    Patch *patches = (Patch *)malloc(cells * ga * sizeof(Patch));
    float *grid = (float *)malloc(cells * sizeof(float));
    int *turn = (int *)malloc(cells * sizeof(int));
    float *points = (float *)calloc((size_t)angles * ART_BANDS * 2, sizeof(float));
    v4 *full = (v4 *)malloc(ART_SIZE(ART_SIDE) * sizeof(float));
    float *found = (float *)malloc(((size_t)cards * ART_HITS * ART_OUT + 1) * sizeof(float));
    jint *sp = (*env)->GetIntArrayElements(env, spans, 0);
    jint *px = (*env)->GetIntArrayElements(env, pixels, 0);
    Field big = {0}, half = {0};
    size_t count = 0;
    jfloatArray result = 0;
    if (large && small && patches && grid && turn && points && found && full && sp && px) {
        const int32_t *few = sp + (size_t)angles * ART_SPAN(ART_SIDE);
        float *less = points + angles * ART_BANDS;
        count_points(sp, angles, ART_SIDE, points);
        count_points(few, angles, ART_HALF, less);
        Image im = {px, w, h, stride};
        shrink(&im, x0, y0, step, rw, rh, large);
        for (int y = 0; y < hh; y++) for (int x = 0; x < hw; x++) {
            const v4 *p = large + (size_t)(y * 2) * rw + x * 2;
            small[(size_t)y * hw + x] = (p[0] + p[1] + p[rw] + p[rw + 1]) * 0.25f;
        }
        int ready = prepare(&big, large, rw, rh, ART_SIDE) && prepare(&half, small, hw, hh, ART_HALF);
        if (ready) for (int a = 0; a < ga; a++) for (int y = 0; y < gy; y++) for (int x = 0; x < gx; x++)
            measure(&half, few + (firstAngle + a * 2) * ART_SPAN(ART_HALF), x, y, patches + ((size_t)a * gy + y) * gx + x);
        for (jsize card = 0; ready && card < cards; card++) {
            jfloatArray array = (jfloatArray)(*env)->GetObjectArrayElement(env, arts, card);
            jintArray packed = (jintArray)(*env)->GetObjectArrayElement(env, packs, card);
            jfloat *tiny = array && (*env)->GetArrayLength(env, array) >= angles * ART_SIZE(ART_HALF) ? (*env)->GetFloatArrayElements(env, array, 0) : 0;
            jint *pack = packed && (*env)->GetArrayLength(env, packed) >= angles * ART_SIDE * ART_SIDE ? (*env)->GetIntArrayElements(env, packed, 0) : 0;
            if (tiny && pack) {
                for (size_t i = 0; i < cells; i++) grid[i] = -9;
                for (int a = 0; a < ga; a++) {
                    int angle = firstAngle + a * 2;
                    for (int y = 0; y < gy; y++) for (int x = 0; x < gx; x++) {
                        float score[ART_BANDS];
                        size_t i = (size_t)y * gx + x;
                        rate(&half, few + angle * ART_SPAN(ART_HALF), less + angle * ART_BANDS, (const v4 *)(tiny + (size_t)angle * ART_SIZE(ART_HALF)),
                             patches + (size_t)a * cells + i, x, y, score);
                        float v = overall(score, need);
                        if (v > grid[i]) {
                            grid[i] = v;
                            turn[i] = angle;
                        }
                    }
                }
                for (int k = 0; k < ART_HITS; k++) {
                    size_t best = 0;
                    for (size_t i = 1; i < cells; i++) if (grid[i] > grid[best]) best = i;
                    if (grid[best] < -slack) break;
                    int bx = (int)(best % gx), by = (int)(best / gx), hx = 0, hy = 0, ha = 0;
                    float value = -9, notes[ART_BANDS] = {0};
                    for (int a = turn[best] - 1; a <= turn[best] + 1; a++) {
                        if (a < firstAngle || a > lastAngle) continue;
                        unpack(pack + (size_t)a * ART_SIDE * ART_SIDE, sp + a * ART_SPAN(ART_SIDE), full);
                        for (int y = by * 2 - 1; y <= by * 2 + 2; y++) for (int x = bx * 2 - 1; x <= bx * 2 + 2; x++) {
                            if (x < 0 || y < 0 || x + ART_SIDE > rw || y + ART_SIDE > rh) continue;
                            Patch p;
                            float score[ART_BANDS];
                            const int32_t *span = sp + a * ART_SPAN(ART_SIDE);
                            measure(&big, span, x, y, &p);
                            rate(&big, span, points + a * ART_BANDS, full, &p, x, y, score);
                            float v = overall(score, need);
                            if (v <= value) continue;
                            value = v;
                            for (int b = 0; b < ART_BANDS; b++) notes[b] = score[b];
                            hx = x;
                            hy = y;
                            ha = a;
                        }
                    }
                    if (value >= 0) {
                        float *to = found + count++ * ART_OUT;
                        to[0] = (float)card;
                        to[1] = (float)ha;
                        to[2] = (float)hx;
                        to[3] = (float)hy;
                        for (int b = 0; b < ART_BANDS; b++) to[4 + b] = notes[b];
                    }
                    // La misma copia no cuenta dos veces: se borra su entorno
                    for (int y = by - 7; y <= by + 7; y++) for (int x = bx - 3; x <= bx + 3; x++)
                        if (x >= 0 && y >= 0 && x < gx && y < gy) grid[(size_t)y * gx + x] = -9;
                }
            }
            if (tiny) (*env)->ReleaseFloatArrayElements(env, array, tiny, JNI_ABORT);
            if (pack) (*env)->ReleaseIntArrayElements(env, packed, pack, JNI_ABORT);
            if (array) (*env)->DeleteLocalRef(env, array);
            if (packed) (*env)->DeleteLocalRef(env, packed);
        }
        result = (*env)->NewFloatArray(env, (jsize)(count * ART_OUT));
        if (result && count) (*env)->SetFloatArrayRegion(env, result, 0, (jsize)(count * ART_OUT), found);
    }
    if (px) (*env)->ReleaseIntArrayElements(env, pixels, px, JNI_ABORT);
    if (sp) (*env)->ReleaseIntArrayElements(env, spans, sp, JNI_ABORT);
    free((void *)big.sum);
    free((void *)half.sum);
    free(found);
    free(full);
    free(points);
    free(turn);
    free(grid);
    free(patches);
    free(small);
    free(large);
    return result;
}
