// 换掉 libass-android 装的 libass 消息回调：照旧按原来的级别写进日志，另外把选字体的消息
// （以 "fontselect: " 开头）存下来，由 Kotlin 取走，播放信息里列出哪些字体用了替代字体。
//
// 同一时间只有一次播放，存的消息只属于最近一次 nativeInstall 的 libass；
// 上一次播放的 libass 释放前还可能发消息，按 data 里的编号丢掉。

#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

// 和 libass-android 一样，日志里还是这个标签
#define LOG_TAG "SubtitleRenderer"
#define MAX_LINE 1024
// 选字体的结果有缓存，同样的消息只记一次；一部片子一般几十条
#define MAX_LINES 512
#define FONTSELECT_PREFIX "fontselect: "

typedef void (*ass_message_callback)(int level, const char *fmt, va_list args, void *data);
typedef void (*ass_set_message_cb_function)(void *library, ass_message_callback callback, void *data);

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static char *lines[MAX_LINES];
static int line_count;
static int drained_count;
static intptr_t current_token;
static intptr_t next_token = 1;

static void clear_lines_locked(void) {
    for (int i = 0; i < line_count; i++) free(lines[i]);
    line_count = 0;
    drained_count = 0;
}

static void on_message(int level, const char *fmt, va_list args, void *data) {
    // 和 libass-android 一样：不要调试级别的消息，警告以下按警告写
    if (level > 4) return;
    char line[MAX_LINE];
    vsnprintf(line, sizeof(line), fmt, args);
    __android_log_write(level >= 2 ? ANDROID_LOG_WARN : ANDROID_LOG_ERROR, LOG_TAG, line);
    if (strncmp(line, FONTSELECT_PREFIX, strlen(FONTSELECT_PREFIX)) != 0) return;

    pthread_mutex_lock(&lock);
    if ((intptr_t) data == current_token && line_count < MAX_LINES) {
        int seen = 0;
        for (int i = 0; i < line_count; i++) {
            if (strcmp(lines[i], line) == 0) {
                seen = 1;
                break;
            }
        }
        if (!seen) {
            char *copy = strdup(line);
            if (copy != NULL) lines[line_count++] = copy;
        }
    }
    pthread_mutex_unlock(&lock);
}

// 给 library 换上回调，返回这次的编号；找不到 libass 时返回 0。
JNIEXPORT jint JNICALL Java_io_github_gladtbam_koi_player_engine_AssMessages_nativeInstall(
    JNIEnv *env, jclass clazz, jlong library) {
    (void) env;
    (void) clazz;
    if (library == 0) return 0;
    // libass.so 已经由 libass-android 加载，这里只是拿到它
    void *handle = dlopen("libass.so", RTLD_NOW | RTLD_NOLOAD);
    if (handle == NULL) handle = dlopen("libass.so", RTLD_NOW);
    if (handle == NULL) {
        __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "找不到 libass.so：%s", dlerror());
        return 0;
    }
    ass_set_message_cb_function set_callback = (ass_set_message_cb_function) dlsym(handle, "ass_set_message_cb");
    if (set_callback == NULL) {
        __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "libass.so 里没有 ass_set_message_cb");
        return 0;
    }

    pthread_mutex_lock(&lock);
    clear_lines_locked();
    intptr_t token = next_token++;
    current_token = token;
    pthread_mutex_unlock(&lock);

    set_callback((void *) (intptr_t) library, on_message, (void *) token);
    return (jint) token;
}

// 取走上次以后新记下的消息，每条是 UTF-8 字节（字体名不一定是合法的 UTF-8，在 Kotlin 里解码）。
// 编号不是最近一次的时返回 null。
JNIEXPORT jobjectArray JNICALL Java_io_github_gladtbam_koi_player_engine_AssMessages_nativeDrain(
    JNIEnv *env, jclass clazz, jint token) {
    (void) clazz;
    jclass byte_array_class = (*env)->FindClass(env, "[B");
    if (byte_array_class == NULL) return NULL;

    pthread_mutex_lock(&lock);
    if ((intptr_t) token != current_token) {
        pthread_mutex_unlock(&lock);
        return NULL;
    }
    int count = line_count - drained_count;
    jobjectArray result = (*env)->NewObjectArray(env, count, byte_array_class, NULL);
    for (int i = 0; result != NULL && i < count; i++) {
        const char *line = lines[drained_count + i];
        jsize length = (jsize) strlen(line);
        jbyteArray bytes = (*env)->NewByteArray(env, length);
        if (bytes == NULL) {
            result = NULL;
            break;
        }
        (*env)->SetByteArrayRegion(env, bytes, 0, length, (const jbyte *) line);
        (*env)->SetObjectArrayElement(env, result, i, bytes);
        (*env)->DeleteLocalRef(env, bytes);
    }
    if (result != NULL) drained_count = line_count;
    pthread_mutex_unlock(&lock);
    return result;
}
