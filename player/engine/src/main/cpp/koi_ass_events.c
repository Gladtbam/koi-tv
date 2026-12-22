// 列出 libass 字幕轨里每句对白的时间，跳到上一句、下一句字幕时用。

#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

// 和 libass 0.17 的 ass_types.h 一致。这几个是公开的结构，只会在后面加新的成员
typedef struct {
    long long start;     // 毫秒
    long long duration;  // 毫秒
    int read_order;
    int layer;
    int style;
    char *name;
    int margin_left;
    int margin_right;
    int margin_vertical;
    char *effect;
    char *text;
    void *render_private;
} event_t;

typedef struct {
    int style_count;
    int max_styles;
    int event_count;
    int max_events;
    void *styles;
    event_t *events;
} track_t;

#define VALUES_PER_LINE 3
#define FNV_OFFSET 0xcbf29ce484222325ULL
#define FNV_PRIME 0x100000001b3ULL

static bool starts_with(const char *text, const char *prefix) {
    return strncmp(text, prefix, strlen(prefix)) == 0;
}

// 看一个 {...} 里的标签。effect：有定位、裁剪、卡拉 OK 这些标签，是特效字；drawing：后面的文字是绘图命令
static const char *read_tags(const char *p, bool *effect, bool *drawing) {
    for (; *p != '\0' && *p != '}'; p++) {
        if (*p != '\\') continue;
        const char *tag = p + 1;
        if (starts_with(tag, "pos(") || starts_with(tag, "move(") || starts_with(tag, "org(") ||
            starts_with(tag, "clip(") || starts_with(tag, "iclip(") || *tag == 'k' || *tag == 'K') {
            *effect = true;
        } else if (*tag == 'p' && tag[1] >= '0' && tag[1] <= '9') {
            *drawing = tag[1] != '0';
            if (*drawing) *effect = true;
        }
    }
    return *p == '}' ? p + 1 : p;
}

// 看得见的文字的哈希；没有看得见的文字时返回 0。标签写错的 { 没有对应的 } 时后面都不算文字，和 libass 有出入也没关系
static uint64_t visible_text_hash(const char *p, bool *effect) {
    uint64_t hash = FNV_OFFSET;
    bool visible = false;
    bool drawing = false;
    while (*p != '\0') {
        if (*p == '{') {
            p = read_tags(p + 1, effect, &drawing);
            continue;
        }
        if (*p == '\\' && (p[1] == 'N' || p[1] == 'n' || p[1] == 'h')) {
            p += 2;
            continue;
        }
        if (!drawing && (unsigned char) *p > ' ') {
            visible = true;
            hash = (hash ^ (unsigned char) *p) * FNV_PRIME;
        }
        p++;
    }
    if (!visible) return 0;
    return hash == 0 ? 1 : hash;
}

// 每句写三个数：开始、结束（毫秒）和文字的哈希，返回写了几个数
static size_t collect(const track_t *track, bool dialogue_only, jlong *out) {
    size_t count = 0;
    for (int i = 0; i < track->event_count; i++) {
        const event_t *event = &track->events[i];
        if (event->text == NULL || event->duration <= 0) continue;
        bool effect = event->effect != NULL && event->effect[0] != '\0';
        uint64_t hash = visible_text_hash(event->text, &effect);
        if (hash == 0 || (dialogue_only && effect)) continue;
        out[count++] = event->start;
        out[count++] = event->start + event->duration;
        out[count++] = (jlong) hash;
    }
    return count;
}

// 调用时要拿着这条字幕轨的锁。一句对白都没有时（有的字幕给每句对白都写了位置）改列所有看得见的文字
JNIEXPORT jlongArray JNICALL
Java_io_github_gladtbam_koi_player_engine_AssDialogue_nativeLines(JNIEnv *env, jclass clazz, jlong pointer) {
    (void) clazz;
    const track_t *track = (const track_t *) (intptr_t) pointer;
    if (track == NULL || track->events == NULL || track->event_count <= 0) return (*env)->NewLongArray(env, 0);
    jlong *values = malloc((size_t) track->event_count * VALUES_PER_LINE * sizeof(jlong));
    if (values == NULL) return NULL;
    size_t count = collect(track, true, values);
    if (count == 0) count = collect(track, false, values);
    jlongArray result = (*env)->NewLongArray(env, (jsize) count);
    if (result != NULL) (*env)->SetLongArrayRegion(env, result, 0, (jsize) count, values);
    free(values);
    return result;
}
