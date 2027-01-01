package io.github.gladtbam.koi

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.runner.RunWith

/** 见 [RealServerTest]，测试参数是 emby。 */
@RunWith(AndroidJUnit4::class)
class RealEmbyTest : RealServerTest("emby", ::RealEmby)
