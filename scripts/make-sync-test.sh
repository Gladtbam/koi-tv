#!/usr/bin/env bash
# 生成“声音测试”页校准音画同步用的短片：小球每 2 秒从左到右走一趟，经过中线的那一帧闪一下，同时响一声。
# 刻度每格 100 毫秒。画面 60 帧，声音是 FLAC（没有 AAC 那样的编码延迟），所以闪和响在文件里对得准。
# 用法：scripts/make-sync-test.sh [输出文件]，需要带 libx264 的 ffmpeg。
set -euo pipefail

out="${1:-feature/player/src/main/res/raw/sound_sync_test.mkv}"
mkdir -p "$(dirname "$out")"

size=960x540
rate=60
seconds=20
# 每毫秒 0.4 像素：一趟 800 像素，一格 40 像素
ticks=""
for step in -4 -3 -2 -1 1 2 3 4; do
    ticks+=",drawbox=x=iw/2-1+${step}*40:y=ih/2-14:w=2:h=28:color=0x5A6470:t=fill"
done

ffmpeg -hide_banner -loglevel error -y \
    -f lavfi -i "color=c=0x14181E:s=$size:r=$rate:d=$seconds" \
    -f lavfi -i "color=c=white:s=36x36:r=$rate:d=$seconds,format=yuva420p,geq=lum=235:cb=128:cr=128:a='255*lte(hypot(X-17.5,Y-17.5),17)'" \
    -f lavfi -i "color=c=white:s=200x200:r=$rate:d=$seconds,format=yuva420p,geq=lum=235:cb=128:cr=128:a='255*lte(hypot(X-99.5,Y-99.5),99)'" \
    -f lavfi -i "aevalsrc=exprs='0.4*sin(2*PI*1000*t)*gte(mod(t\,2)\,1)*lt(mod(t\,2)\,1.05)|0.4*sin(2*PI*1000*t)*gte(mod(t\,2)\,1)*lt(mod(t\,2)\,1.05)':s=48000:d=$seconds" \
    -filter_complex "
        [0]drawbox=x=(iw-800)/2:y=ih/2-1:w=800:h=2:color=0x5A6470:t=fill$ticks,drawbox=x=iw/2-2:y=ih/2-60:w=4:h=120:color=0x8AB4F8:t=fill[track];
        [track][2]overlay=x=(W-w)/2:y=(H-h)/2:enable='gte(mod(t,2),0.9999)*lt(mod(t,2),1.0999)'[flash];
        [flash][1]overlay=x='W/2-w/2+(mod(t,2)-1)*400':y=(H-h)/2,format=yuv420p[v]" \
    -map "[v]" -map 3:a -map_metadata -1 -fflags +bitexact -flags:v +bitexact \
    -c:v libx264 -profile:v main -preset veryslow -crf 22 -g $((rate * 2)) -c:a flac \
    "$out"
ls -l "$out"
