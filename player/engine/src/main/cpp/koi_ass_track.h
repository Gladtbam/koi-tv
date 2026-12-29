// 和 libass 0.17 的 ass_types.h 一致。这几个是公开的结构，只会在后面加新的成员

#ifndef KOI_ASS_TRACK_H
#define KOI_ASS_TRACK_H

#include <stdint.h>

typedef struct {
    char *name;
    char *font_name;
    double font_size;
    uint32_t colours[4];
    int bold, italic, underline, strike_out;
    double scale_x;  // 1 是原来的大小
    double scale_y;
    double spacing;
    double angle;
    int border_style;
    double outline;
    double shadow;
    int alignment, margin_left, margin_right, margin_vertical, encoding;
    int treat_font_name_as_pattern;
    double blur;
    int justify;
} style_t;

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
    style_t *styles;
    event_t *events;
    char *style_format;
    char *event_format;
    int track_type;
    int play_res_x;
    int play_res_y;
    double timer;
    int wrap_style;  // 2 是不自动换行
} track_t;

#endif
