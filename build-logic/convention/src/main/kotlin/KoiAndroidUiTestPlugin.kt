import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

/**
 * 有界面测试（src/androidTest）的模块用，在模拟器或电视上跑。测试库只在测试安装包里。
 * 需要在 koi.android.library（或 koi.android.application）之后应用。
 */
class KoiAndroidUiTestPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            extensions.configure<CommonExtension> {
                defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
            dependencies {
                add("androidTestImplementation", project(":core:uitest"))
            }
        }
    }
}
