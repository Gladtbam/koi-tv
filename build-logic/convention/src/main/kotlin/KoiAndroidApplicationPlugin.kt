import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class KoiAndroidApplicationPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.application")
            extensions.configure<ApplicationExtension> {
                configureKoiAndroid()
                defaultConfig.targetSdk = KoiBuild.TARGET_SDK
            }
            extensions.configure<ApplicationAndroidComponentsExtension> { uiTestsOnlyWhereWritten(this) }
            addSecurityConstraints()
        }
    }
}
