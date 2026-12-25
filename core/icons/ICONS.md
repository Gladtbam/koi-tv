# 图标来源

`src/main/res/drawable` 里的图标来自 Google 的 [Material Symbols](https://github.com/google/material-design-icons)，
许可证是 [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0)。

- 仓库：google/material-design-icons，提交 `10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7`
- 路径：`symbols/android/<名字>/materialsymbolsoutlined/`
- 变体：Outlined、grade -25（深色背景上笔画不发虚）、24px；`<名字>_gradN25_24px.xml` 存为 `ic_<名字>.xml`，
  填充版 `<名字>_gradN25fill1_24px.xml` 存为 `ic_<名字>_filled.xml`

除下面两个以外，每个文件只改了一处，并在开头注明：原文件的 `android:tint="?attr/colorControlNormal"` 引用的是 AppCompat 的属性，
Koi 不用 AppCompat，编译时找不到，所以改成框架自带的 `?android:attr/colorControlNormal`。界面上的颜色由 `KoiIcon` 的 tint 决定。

`ic_seek_back.xml` 和 `ic_seek_forward.xml` 取自 `replay_10` 和 `forward_30`，另外去掉了中间的数字，只留箭头：秒数可以在设置里改，
由界面写在箭头中间。原图标的描边和填充两版相同，所以各只有一个文件。`ic_history.xml` 和 `ic_more_horiz.xml` 的两版也相同，同样各只有一个文件。

加新图标时照这个规则从同一个仓库取，做同样的修改，并更新上面的提交。
