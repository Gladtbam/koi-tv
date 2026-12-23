import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/** 不依赖 Android 的纯 Kotlin 模块。 */
class KoiJvmLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("org.jetbrains.kotlin.jvm")
            extensions.configure<JavaPluginExtension> {
                sourceCompatibility = KoiBuild.JAVA_VERSION
                targetCompatibility = KoiBuild.JAVA_VERSION
            }
            extensions.configure<KotlinJvmProjectExtension> {
                compilerOptions.jvmTarget.set(JvmTarget.fromTarget(KoiBuild.JAVA_VERSION.toString()))
            }
            // 纯 Kotlin 模块的测试任务叫 test，CI 和 CONTRIBUTING 里跑的是 testDebugUnitTest，加个同名的才不会漏掉
            tasks.register("testDebugUnitTest") { dependsOn("test") }
        }
    }
}
