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
