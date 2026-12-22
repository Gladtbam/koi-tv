// 设置 libass 渲染器的边距，画面放大、有一部分在屏幕外时用。libass-android 没有提供这个接口。

#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <stddef.h>
#include <stdint.h>

#define LOG_TAG "KoiAssMargins"

typedef void (*ass_set_margins_function)(void *renderer, int top, int bottom, int left, int right);
typedef void (*ass_set_use_margins_function)(void *renderer, int use);

static pthread_once_t once = PTHREAD_ONCE_INIT;
static ass_set_margins_function set_margins;
static ass_set_use_margins_function set_use_margins;

static void find_functions(void) {
    // libass.so 已经由 libass-android 加载，这里只是拿到它
    void *handle = dlopen("libass.so", RTLD_NOW | RTLD_NOLOAD);
    if (handle == NULL) handle = dlopen("libass.so", RTLD_NOW);
    if (handle != NULL) {
        set_margins = (ass_set_margins_function) dlsym(handle, "ass_set_margins");
        set_use_margins = (ass_set_use_margins_function) dlsym(handle, "ass_set_use_margins");
    }
    if (set_margins == NULL || set_use_margins == NULL) {
        __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "libass.so 里没有设置边距的函数");
    }
}

JNIEXPORT void JNICALL
Java_io_github_gladtbam_koi_player_engine_AssMargins_nativeSet(
        JNIEnv *env, jclass clazz, jlong renderer, jint horizontal, jint vertical) {
    (void) env;
    (void) clazz;
    if (renderer == 0) return;
    pthread_once(&once, find_functions);
    if (set_margins == NULL || set_use_margins == NULL) return;
    void *native = (void *) (intptr_t) renderer;
    // 打开以后，没有定位的对白按画布的上下边排，不按画面的边
    set_use_margins(native, horizontal != 0 || vertical != 0);
    set_margins(native, vertical, vertical, horizontal, horizontal);
}
