// 去掉大得离谱的字幕，免得画它时用光内存。
//
// libass 不管一个字、一个图形有多大，都先把它整个画出来再裁剪。字幕里的字号、缩放、描边或者绘图命令坏成很大的数时，
// 画一帧就要几百 MB 到几 GB，系统会直接杀掉整个应用。画之前估一下每一句要画多大的面积，太大的不画。

#include <jni.h>
#include <math.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>

#include "koi_ass_track.h"

// 一句里所有的图加起来最多是画面面积的多少倍。正常的最多几倍：比画面大一圈的遮罩，或者占满画面的几个大字
#define MAX_SCREENS 25.0

// 字和绘图的宽高都按画面的高度换算，画面按 16:9 算
#define SCREEN_ASPECT (16.0 / 9.0)

typedef struct {
    double width;
    double height;
} area_t;

// 一句里用到的最大的数，单位是脚本里的像素。标签可以改好几次，每样都取最大的
typedef struct {
    double font_size;
    double scale_x;
    double scale_y;
    double outline;
    area_t drawing;  // 还没乘缩放
    area_t clip;
    int characters;
} extent_t;

static bool starts_with(const char *text, const char *prefix) {
    return strncmp(text, prefix, strlen(prefix)) == 0;
}

static double larger(double current, double value) {
    value = fabs(value);
    return value > current ? value : current;
}

static void add_style(extent_t *extent, const style_t *style) {
    extent->font_size = larger(extent->font_size, style->font_size);
    extent->scale_x = larger(extent->scale_x, style->scale_x);
    extent->scale_y = larger(extent->scale_y, style->scale_y);
    extent->outline = larger(extent->outline, style->outline);
}

// 标签后面的数，可以写在括号里。没有数时返回 fallback
static double tag_number(const char *p, double fallback) {
    while (*p == ' ' || *p == '(') p++;
    char *end;
    double value = strtod(p, &end);
    return end == p || isnan(value) ? fallback : value;
}

// 绘图命令围住的范围，读到 end 或者结尾为止，和 area 里原来的合在一起取大的。坐标总是 x、y 交替
static void add_drawing(area_t *area, const char *p, const char *end, int level) {
    double low[2] = {0, 0};
    double high[2] = {0, 0};
    int axis = 0;
    while (*p != '\0' && p < end) {
        char *after;
        double value = strtod(p, &after);
        // 命令是单个字母；strtod 会把 n、i 开头的 nan、inf 也当作数
        if (after == p || (*p >= 'a' && *p <= 'z')) {
            p++;
            continue;
        }
        low[axis] = fmin(low[axis], value);
        high[axis] = fmax(high[axis], value);
        axis ^= 1;
        p = after;
    }
    double unit = level > 1 ? ldexp(1, 1 - level) : 1;
    area->width = larger(area->width, (high[0] - low[0]) * unit);
    area->height = larger(area->height, (high[1] - low[1]) * unit);
}

// clip( 或 iclip( 后面：四个数是矩形，不用画；带 m 的是图形，前面可以有缩放级别
static void read_clip(const char *p, extent_t *extent) {
    const char *end = p + strcspn(p, ")}");
    const char *shape = p + strcspn(p, "m)}");
    if (shape >= end) return;
    const char *comma = memchr(p, ',', (size_t) (shape - p));
    add_drawing(&extent->clip, shape, end, comma == NULL ? 1 : atoi(p));
}

// 看一个 {...} 里的标签，返回 } 的位置。level 是绘图级别，0 是文字
static const char *read_tags(const char *p, const track_t *track, extent_t *extent, int *level) {
    for (; *p != '\0' && *p != '}'; p++) {
        if (*p != '\\') continue;
        const char *tag = p + 1;
        while (*tag == ' ') tag++;
        if (starts_with(tag, "fscx")) {
            extent->scale_x = larger(extent->scale_x, tag_number(tag + 4, 0) / 100);
        } else if (starts_with(tag, "fscy")) {
            extent->scale_y = larger(extent->scale_y, tag_number(tag + 4, 0) / 100);
        } else if (starts_with(tag, "fs") && tag[2] != 'p' && tag[2] != 'c') {
            const char *value = tag + 2 + strspn(tag + 2, " (");
            double number = tag_number(value, 0);
            // 带正负号的是在现在的字号上增减几成
            bool relative = *value == '+' || *value == '-';
            extent->font_size = larger(extent->font_size, relative ? extent->font_size * (1 + number / 10) : number);
        } else if (starts_with(tag, "bord")) {
            extent->outline = larger(extent->outline, tag_number(tag + 4, 0));
        } else if (starts_with(tag, "xbord") || starts_with(tag, "ybord")) {
            extent->outline = larger(extent->outline, tag_number(tag + 5, 0));
        } else if (starts_with(tag, "clip")) {
            read_clip(tag + 4, extent);
        } else if (starts_with(tag, "iclip")) {
            read_clip(tag + 5, extent);
        } else if (*tag == 'p' && tag[1] >= '0' && tag[1] <= '9') {
            *level = atoi(tag + 1);
        } else if (*tag == 'r') {
            size_t length = strcspn(tag + 1, "\\})");
            for (int i = 0; i < track->style_count; i++) {
                const style_t *style = &track->styles[i];
                if (style->name != NULL && strlen(style->name) == length && strncmp(style->name, tag + 1, length) == 0) add_style(extent, style);
            }
        }
    }
    return p;
}

static area_t screen_size(const track_t *track) {
    area_t screen = {track->play_res_x, track->play_res_y};
    // 没写时 libass 用的默认值
    if (screen.width <= 0 && screen.height <= 0) return (area_t) {384, 288};
    if (screen.height <= 0) screen.height = fmax(1, screen.width * 3 / 4);
    if (screen.width <= 0) screen.width = fmax(1, screen.height * 4 / 3);
    return screen;
}

static bool is_oversized(const track_t *track, const event_t *event, area_t screen) {
    extent_t extent = {0};
    if (event->style >= 0 && event->style < track->style_count) add_style(&extent, &track->styles[event->style]);
    int level = 0;
    const char *p = event->text;
    while (*p != '\0') {
        // 没有配对的 } 时，libass 把 { 和后面的标签都当作文字画出来
        if (*p == '{' && strchr(p, '}') != NULL) {
            p = read_tags(p + 1, track, &extent, &level) + 1;
        } else if (level > 0) {
            const char *end = p + 1 + strcspn(p + 1, "{");
            add_drawing(&extent.drawing, p, end, level);
            p = end;
        } else {
            // 数 UTF-8 的字，不数空白
            if ((unsigned char) *p > ' ' && ((unsigned char) *p & 0xC0) != 0x80) extent.characters++;
            p++;
        }
    }
    // 下面都是画面的几倍。描边的宽按画面的宽度换算，和字不一样
    double unit_x = extent.scale_x / (screen.height * SCREEN_ASPECT);
    double unit_y = extent.scale_y / screen.height;
    double outline_x = 2 * extent.outline / screen.width;
    double outline_y = 2 * extent.outline / screen.height;
    double text = (extent.font_size * unit_x + outline_x) * (extent.font_size * unit_y + outline_y) * extent.characters;
    double drawing = 0;
    if (extent.drawing.width > 0 || extent.drawing.height > 0) {
        drawing = (extent.drawing.width * unit_x + outline_x) * (extent.drawing.height * unit_y + outline_y);
    }
    double clip = extent.clip.width / screen.width * (extent.clip.height / screen.height);
    // 坏数可能算成无穷大或者 NaN，都不算在范围里
    return !(text + drawing + clip <= MAX_SCREENS);
}

// 从第 from 句开始看，把太大的那几句的文字清空，返回看到了第几句。调用时要拿着这条字幕轨的锁
JNIEXPORT jint JNICALL
Java_io_github_gladtbam_koi_player_engine_OversizedSubtitles_nativeClear(JNIEnv *env, jclass clazz, jlong pointer, jint from) {
    (void) env;
    (void) clazz;
    track_t *track = (track_t *) (intptr_t) pointer;
    if (track == NULL || track->events == NULL) return 0;
    // 句子比上次少，是清空过重新读的
    if (from > track->event_count) from = 0;
    area_t screen = screen_size(track);
    for (int i = from; i < track->event_count; i++) {
        event_t *event = &track->events[i];
        if (event->text != NULL && is_oversized(track, event, screen)) event->text[0] = '\0';
    }
    return track->event_count;
}
