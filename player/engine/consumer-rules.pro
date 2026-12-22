# AssFontLog 用反射读 libass-android 里 Ass 的 nativeAss 字段（libass 的 ASS_Library 指针）。
# libass-android 自己的规则已经保留了 Ass 的所有成员，这里再写一遍，免得它以后改了规则。
-keepclassmembers class io.github.peerless2012.ass.Ass {
    long nativeAss;
}

# AssRendererSettings 用反射读 AssRender 的渲染器指针和锁，规则同上
-keepclassmembers class io.github.peerless2012.ass.AssRender {
    long nativeRender;
    java.util.concurrent.locks.ReentrantLock lock;
}

# AssDialogue 用反射读 AssTrack 的锁，规则同上
-keepclassmembers class io.github.peerless2012.ass.AssTrack {
    java.util.concurrent.locks.ReentrantLock lock;
}
