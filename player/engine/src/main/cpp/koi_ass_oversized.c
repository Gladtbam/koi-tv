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

// 画一段文字或图形时用到的数，单位是脚本里的像素
typedef struct {
    const style_t *style;  // 标签后面没写数时用它的
    double font_size;
    double scale_x;
    double scale_y;
    double outline;
    double spacing;
    double shear_x;
    double shear_y;
    bool rotated;
    bool boxed;  // 文字后面垫一整块底色，不描边，和字一样会旋转、倾斜
} look_t;

// 读到一句的哪里了
typedef struct {
    look_t look;
    int level;  // 绘图级别，0 是文字
    area_t clip;
} state_t;

static const style_t no_style;

static bool starts_with(const char *text, const char *prefix) {
    return strncmp(text, prefix, strlen(prefix)) == 0;
}

static double larger(double current, double value) {
    value = fabs(value);
    return value > current ? value : current;
}

// \t(...) 里的数是慢慢变过去的，中间画出来的可能比最后的大，取大的
static void change(double *current, double value, bool animated) {
    *current = animated ? larger(*current, value) : fabs(value);
}

static look_t look_of(const style_t *style) {
    return (look_t) {
        .style = style,
        .font_size = fabs(style->font_size),
        .scale_x = fabs(style->scale_x),
        .scale_y = fabs(style->scale_y),
        .outline = fabs(style->outline),
        .spacing = fabs(style->spacing),
        .rotated = style->angle != 0,
        .boxed = style->border_style == 3,
    };
}

// strtod 还认 inf、nan 和以它们开头的词（比如 Information），libass 不认
static bool is_number(const char *p) {
    if (*p == '+' || *p == '-') p++;
    return (*p >= '0' && *p <= '9') || *p == '.';
}

// 标签后面的数，可以写在括号里。没有数时返回 fallback
static double tag_number(const char *p, double fallback) {
    while (*p == ' ' || *p == '(') p++;
    if (!is_number(p)) return fallback;
    char *end;
    double value = strtod(p, &end);
    return end == p ? fallback : value;
}

// 绘图级别，每高一级坐标小一半。坏数可能大得转不成整数，超过 30 时图形已经比一个像素还小
static int drawing_level(const char *p, int fallback) {
    return (int) fmin(fmax(tag_number(p, fallback), 0), 30);
}

// 绘图命令围住的范围，读到 end 或者结尾为止，和 area 里原来的合在一起取大的。坐标总是 x、y 交替
static void add_drawing(area_t *area, const char *p, const char *end, int level) {
    double low[2] = {0, 0};
    double high[2] = {0, 0};
    int axis = 0;
    while (*p != '\0' && p < end) {
        char *after = (char *) p;
        double value = is_number(p) ? strtod(p, &after) : 0;
        // 命令是单个字母
        if (after == p) {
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
static void read_clip(const char *p, area_t *clip) {
    const char *end = p + strcspn(p, ")}");
    const char *shape = p + strcspn(p, "m)}");
    if (shape >= end) return;
    const char *comma = memchr(p, ',', (size_t) (shape - p));
    add_drawing(clip, shape, end, comma == NULL ? 1 : drawing_level(p, 1));
}

// \r 后面的样式名，没写或者没有这个样式时是这一句原来的
static const style_t *find_style(const track_t *track, const char *name, const style_t *fallback) {
    size_t length = strcspn(name, "\\})");
    for (int i = track->style_count - 1; i >= 0; i--) {
        const style_t *style = &track->styles[i];
        if (style->name != NULL && strlen(style->name) == length && strncmp(style->name, name, length) == 0)
            return style;
    }
    return fallback;
}

// 看一个 {...} 里的标签，返回 } 的位置。base 是这一句的样式
static const char *read_tags(const char *p, const track_t *track, const style_t *base, state_t *state) {
    look_t *look = &state->look;
    int depth = 0;
    int animation = 0;  // \t( 是第几层括号，不在里面时是 0
    for (; *p != '\0' && *p != '}'; p++) {
        if (*p == '(') depth++;
        if (*p == ')') {
            if (depth == animation) animation = 0;
            if (depth > 0) depth--;
        }
        if (*p != '\\') continue;
        const char *tag = p + 1;
        while (*tag == ' ') tag++;
        const style_t *style = look->style;
        bool animated = animation > 0;
        if (starts_with(tag, "fscx")) {
            change(&look->scale_x, tag_number(tag + 4, style->scale_x * 100) / 100, animated);
        } else if (starts_with(tag, "fscy")) {
            change(&look->scale_y, tag_number(tag + 4, style->scale_y * 100) / 100, animated);
        } else if (starts_with(tag, "fsp")) {
            change(&look->spacing, tag_number(tag + 3, style->spacing), animated);
        } else if (starts_with(tag, "fs") && tag[2] != 'c') {
            const char *value = tag + 2 + strspn(tag + 2, " (");
            double number = tag_number(value, 0);
            // 带正负号的是在现在的字号上增减几成
            if (*value == '+' || *value == '-') number = look->font_size * (1 + number / 10);
            change(&look->font_size, number <= 0 ? style->font_size : number, animated);
        } else if (starts_with(tag, "fax")) {
            change(&look->shear_x, tag_number(tag + 3, 0), animated);
        } else if (starts_with(tag, "fay")) {
            change(&look->shear_y, tag_number(tag + 3, 0), animated);
        } else if (starts_with(tag, "fr")) {
            look->rotated = true;
        } else if (starts_with(tag, "bord")) {
            change(&look->outline, tag_number(tag + 4, style->outline), animated);
        } else if (starts_with(tag, "xbord") || starts_with(tag, "ybord")) {
            look->outline = larger(look->outline, tag_number(tag + 5, 0));
        } else if (starts_with(tag, "clip")) {
            read_clip(tag + 4, &state->clip);
        } else if (starts_with(tag, "iclip")) {
            read_clip(tag + 5, &state->clip);
        } else if (*tag == 'p' && !(tag[1] >= 'a' && tag[1] <= 'z')) {
            // \pos、\pbo 是别的标签；只写 \p 是回到文字
            state->level = drawing_level(tag + 1, 0);
        } else if (*tag == 'r') {
            *look = look_of(find_style(track, tag + 1, base));
        } else if (*tag == 't' && tag[1 + strspn(tag + 1, " ")] == '(' && animation == 0) {
            animation = depth + 1;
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

// 画这么大的一块要多大的面积，是画面的几倍
static double screens(const look_t *look, area_t size, area_t screen) {
    // 都换算成画面高度的几倍。描边的宽按画面的宽度换算，和字不一样
    double width = size.width * look->scale_x / screen.height + 2 * look->outline / screen.width * SCREEN_ASPECT;
    double height = (size.height * look->scale_y + 2 * look->outline) / screen.height;
    // libass 把倾斜按宽高缩放的比例换算过再用
    double ratio = look->scale_x > 0 && look->scale_y > 0 ? look->scale_x / look->scale_y : 1;
    double sheared_width = width + look->shear_x * ratio * height;
    double sheared_height = height + look->shear_y / ratio * width;
    // 又细又长的转过来以后，围住它的方块大得多
    double side = sheared_width + sheared_height;
    return (look->rotated ? side * side / 2 : sheared_width * sheared_height) / SCREEN_ASPECT;
}

static bool is_tilted(const look_t *look) {
    return look->rotated || look->shear_x > 0 || look->shear_y > 0;
}

// 转过来、倾斜的文字连成一整块画，画面外的也不裁剪。width 是一直没法换行的一串有多宽（算上了横向缩放），中文没有空格也不换行
static double block_screens(const look_t *look, double width, area_t screen) {
    if (width <= 0 || !is_tilted(look)) return 0;
    return screens(look, (area_t) {width / look->scale_x, look->font_size}, screen);
}

// 整句都不自动换行。标签写在哪里都管整句
static bool never_wraps(const track_t *track, const char *text) {
    if (track->wrap_style == 2) return true;
    for (const char *p = strstr(text, "\\q"); p != NULL; p = strstr(p + 2, "\\q")) {
        if (tag_number(p + 2, 0) == 2) return true;
    }
    return false;
}

// 一段 characters 个字的文字。字一个一个地画；垫底色的还要画连字距在内的一整块，旋转后画面外的也不裁剪。
// 平常的字距下，一行写不下会换行，那一块最多和画面一样宽；字距比字还大时，一个字就可能比画面还宽
static double text_screens(const look_t *look, int characters, area_t screen) {
    if (characters == 0) return 0;
    double total = characters * screens(look, (area_t) {look->font_size, look->font_size}, screen);
    if (look->boxed && look->spacing > look->font_size) {
        double width = screen.width + characters * (look->spacing - look->font_size);
        total += screens(look, (area_t) {width, look->font_size}, screen);
    }
    return total;
}

static bool is_oversized(const track_t *track, const event_t *event, area_t screen) {
    bool has_style = event->style >= 0 && event->style < track->style_count;
    const style_t *style = has_style ? &track->styles[event->style] : &no_style;
    state_t state = {.look = look_of(style)};
    const char *last_close = strrchr(event->text, '}');
    bool no_wrap = never_wraps(track, event->text);
    double total = 0;
    int characters = 0;
    // 从上一个能换行的地方到这里有多宽，只算这一段的，和连同前面几段的；以及各自最宽时那一块多大。
    // 中间的标签没有真的改样子时，几段是一整块；卡拉 OK 一个字一段，不能每段都把前面的再加一遍
    double part = 0, part_longest = 0, part_blocks = 0;
    double run = 0, run_longest = 0, run_block = 0;
    const char *p = event->text;
    while (*p != '\0') {
        // 没有配对的 } 时，libass 把 { 和后面的标签都当作文字画出来
        if (*p == '{' && last_close != NULL && p < last_close) {
            total += text_screens(&state.look, characters, screen);
            part_blocks += block_screens(&state.look, part_longest, screen);
            run_block = fmax(run_block, block_screens(&state.look, run_longest, screen));
            characters = 0;
            part = part_longest = 0;
            run_longest = run;
            p = read_tags(p + 1, track, style, &state) + 1;
        } else if (state.level > 0) {
            const char *end = p + 1 + strcspn(p + 1, "{");
            area_t drawing = {0};
            add_drawing(&drawing, p, end, state.level);
            if (drawing.width > 0 || drawing.height > 0) total += screens(&state.look, drawing, screen);
            p = end;
        } else {
            // 数 UTF-8 的字，不数空白
            if ((unsigned char) *p > ' ' && ((unsigned char) *p & 0xC0) != 0x80) characters++;
            if (starts_with(p, "\\N") || starts_with(p, "\\n") || (*p == ' ' && !no_wrap)) {
                part = run = 0;
            } else if (((unsigned char) *p & 0xC0) != 0x80) {
                double step = (state.look.font_size + state.look.spacing) * state.look.scale_x;
                part += step;
                run += step;
                part_longest = fmax(part_longest, part);
                run_longest = fmax(run_longest, run);
            }
            p++;
        }
    }
    total += text_screens(&state.look, characters, screen);
    part_blocks += block_screens(&state.look, part_longest, screen);
    run_block = fmax(run_block, block_screens(&state.look, run_longest, screen));
    total += fmax(part_blocks, run_block);
    total += state.clip.width / screen.width * (state.clip.height / screen.height);
    // 坏数可能算成无穷大或者 NaN，都不算在范围里
    return !(total <= MAX_SCREENS);
}

// 从第 from 句开始看，把太大的那几句的文字清空，返回看到了第几句。调用时要拿着这条字幕轨的锁
JNIEXPORT jint JNICALL Java_io_github_gladtbam_koi_player_engine_OversizedSubtitles_nativeClear(
    JNIEnv *env, jclass clazz, jlong pointer, jint from) {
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
