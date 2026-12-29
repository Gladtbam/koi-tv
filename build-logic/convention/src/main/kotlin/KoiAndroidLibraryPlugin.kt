import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class KoiAndroidLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.library")
            extensions.configure<LibraryExtension> {
                configureKoiAndroid()
            }
            extensions.configure<LibraryAndroidComponentsExtension> {
                uiTestsOnlyWhereWritten(this)
                formatNativeCode(this)
            }
            addSecurityConstraints()
        }
    }
}
