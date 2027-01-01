// 视频缓冲放在 U 盘、存储卡上时，挡住系统在拔盘时发来的 SIGINT。
//
// 拔盘或者在系统设置里弹出时，系统（vold）先给还开着盘上文件的应用发 SIGINT，默认的处理是马上结束应用；
// 过 5 秒再发 SIGTERM。Koi 收到弹出的广播后马上关掉文件，只要挡住第一下就来得及，播放不会中断。

#include <jni.h>
#include <signal.h>
#include <stdbool.h>
#include <string.h>

static struct sigaction previous;
static bool ignoring = false;

JNIEXPORT void JNICALL Java_io_github_gladtbam_koi_player_engine_EjectSignal_nativeIgnore(
    JNIEnv *env, jobject thiz, jboolean ignore) {
    (void) env;
    (void) thiz;
    if (ignore == ignoring) return;
    if (ignore) {
        struct sigaction action;
        memset(&action, 0, sizeof(action));
        action.sa_handler = SIG_IGN;
        ignoring = sigaction(SIGINT, &action, &previous) == 0;
    } else {
        sigaction(SIGINT, &previous, NULL);
        ignoring = false;
    }
}
