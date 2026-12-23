// libass-android 没有提供的渲染器设置：边距（画面放大、有一部分在屏幕外，或者字幕要放进黑边时用）和对白的大小。

#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <stddef.h>
#include <stdint.h>

#define LOG_TAG "KoiAssRenderer"

// ass.h 里的 ASS_OVERRIDE_BIT_SELECTIVE_FONT_SCALE：缩放只对没有定位、裁剪、绘图标签的对白起作用
#define SELECTIVE_FONT_SCALE (1 << 1)

typedef void (*ass_set_margins_function)(void *renderer, int top, int bottom, int left, int right);
typedef void (*ass_set_use_margins_function)(void *renderer, int use);
typedef void (*ass_set_font_scale_function)(void *renderer, double scale);
typedef void (*ass_set_selective_style_override_enabled_function)(void *renderer, int bits);

static pthread_once_t once = PTHREAD_ONCE_INIT;
static ass_set_margins_function set_margins;
static ass_set_use_margins_function set_use_margins;
static ass_set_font_scale_function set_font_scale;
static ass_set_selective_style_override_enabled_function set_selective_style_override_enabled;

static void find_functions(void) {
    // libass.so 已经由 libass-android 加载，这里只是拿到它
    void *handle = dlopen("libass.so", RTLD_NOW | RTLD_NOLOAD);
    if (handle == NULL) handle = dlopen("libass.so", RTLD_NOW);
    if (handle != NULL) {
        set_margins = (ass_set_margins_function) dlsym(handle, "ass_set_margins");
        set_use_margins = (ass_set_use_margins_function) dlsym(handle, "ass_set_use_margins");
        set_font_scale = (ass_set_font_scale_function) dlsym(handle, "ass_set_font_scale");
        set_selective_style_override_enabled = (ass_set_selective_style_override_enabled_function)
                dlsym(handle, "ass_set_selective_style_override_enabled");
    }
    if (set_margins == NULL || set_use_margins == NULL) {
        __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "libass.so 里没有设置边距的函数");
    }
    if (set_font_scale == NULL || set_selective_style_override_enabled == NULL) {
        __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "libass.so 里没有缩放字幕的函数");
    }
}

JNIEXPORT void JNICALL
Java_io_github_gladtbam_koi_player_engine_AssRendererSettings_nativeSetMargins(
        JNIEnv *env, jclass clazz, jlong renderer, jint horizontal, jint top, jint bottom) {
    (void) env;
    (void) clazz;
    if (renderer == 0) return;
    pthread_once(&once, find_functions);
    if (set_margins == NULL || set_use_margins == NULL) return;
    void *native = (void *) (intptr_t) renderer;
    // 打开以后，没有定位的对白按画布的上下边排，不按画面的边
    set_use_margins(native, horizontal != 0 || top != 0 || bottom != 0);
    set_margins(native, top, bottom, horizontal, horizontal);
}

JNIEXPORT void JNICALL
Java_io_github_gladtbam_koi_player_engine_AssRendererSettings_nativeSetDialogueScale(
        JNIEnv *env, jclass clazz, jlong renderer, jdouble scale) {
    (void) env;
    (void) clazz;
    if (renderer == 0) return;
    pthread_once(&once, find_functions);
    if (set_font_scale == NULL || set_selective_style_override_enabled == NULL) return;
    void *native = (void *) (intptr_t) renderer;
    set_selective_style_override_enabled(native, SELECTIVE_FONT_SCALE);
    set_font_scale(native, scale);
}
