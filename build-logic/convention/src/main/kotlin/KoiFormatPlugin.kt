import com.android.build.api.variant.LibraryAndroidComponentsExtension
import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.attributes.Bundling
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileType
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.process.ExecOperations
import org.gradle.work.ChangeType
import org.gradle.work.Incremental
import org.gradle.work.InputChanges

/**
 * 代码格式。用在根项目上，管全部 Kotlin 文件（包括 build-logic 和各个 build.gradle.kts），规则在 .editorconfig 里。
 * 有原生代码的模块另外管自己的 C 和 C++，见 [formatNativeCode]。任务名相同，在根目录一起运行：
 *
 * - `./gradlew formatCheck`：只检查，本地提交前和 CI 都跑它
 * - `./gradlew format`：能改的直接改好
 */
class KoiFormatPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            val ktlint = configurations.create("ktlint") {
                isCanBeConsumed = false
                // 要自带全部依赖的那一个包：分开下载时，Gradle 分不清 Guava 该用安卓版还是 JRE 版
                attributes.attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.SHADOWED))
            }
            dependencies.add(ktlint.name, libs.findLibrary("ktlint-cli").get())
            registerKtlint(CHECK, ktlint, fix = false)
            registerKtlint(FORMAT, ktlint, fix = true)
        }
    }

    private fun Project.registerKtlint(name: String, ktlint: Configuration, fix: Boolean) {
        tasks.register<KtlintTask>(name) {
            group = GROUP
            description = if (fix) "修正 Kotlin 代码的格式" else "检查 Kotlin 代码的格式"
            classpath.from(ktlint)
            sources.from(
                fileTree(rootDir) {
                    include("**/*.kt", "**/*.kts")
                    // .claude 里可能有别的工作区
                    exclude("**/build/**", "**/.*/**")
                },
            )
            rules.from(file(".editorconfig"))
            root.set(layout.projectDirectory)
            this.fix.set(fix)
            marker.set(layout.buildDirectory.file("format/$name.txt"))
            if (fix) outputs.upToDateWhen { false }
        }
    }
}

private const val GROUP = "formatting"
private const val CHECK = "formatCheck"
private const val FORMAT = "format"
private const val HOW_TO_FIX = "有代码不符合格式：运行 ./gradlew format 修正，它改不了的（多半是太长的行）按上面的提示手动换行"

/** 运行 ktlint。检查时只看上次检查以后改过的文件，规则变了或上次没通过才全部重看。 */
abstract class KtlintTask @Inject constructor(private val processes: ExecOperations) : DefaultTask() {
    @get:Classpath
    abstract val classpath: ConfigurableFileCollection

    @get:Incremental
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rules: ConfigurableFileCollection

    @get:Input
    abstract val fix: Property<Boolean>

    @get:Internal
    abstract val root: DirectoryProperty

    /** 没有别的产物：有它 Gradle 才记得哪些文件检查过了。 */
    @get:OutputFile
    abstract val marker: RegularFileProperty

    @TaskAction
    fun run(changes: InputChanges) {
        val directory = root.get().asFile
        val files = if (changes.isIncremental && !fix.get()) {
            changes.getFileChanges(sources)
                .filter { it.changeType != ChangeType.REMOVED && it.fileType == FileType.FILE }
                .map { it.file.relativeTo(directory).invariantSeparatorsPath }
        } else {
            listOf("**/*.kt", "**/*.kts", "!**/build/**")
        }
        if (files.isNotEmpty()) {
            val result = processes.javaexec {
                classpath = this@KtlintTask.classpath
                mainClass.set("io.github.ktlint.core.Main")
                workingDir = directory
                args("--relative")
                if (fix.get()) args("--format")
                args(files)
                isIgnoreExitValue = true
            }
            if (result.exitValue != 0) throw GradleException(HOW_TO_FIX)
        }
        marker.get().asFile.writeText("ok\n")
    }
}

/** 有 `src/main/cpp` 的模块：用 NDK 自带的 clang-format 检查和修正，规则在 .clang-format 里。 */
internal fun Project.formatNativeCode(components: LibraryAndroidComponentsExtension) {
    val native = layout.projectDirectory.dir("src/main/cpp")
    if (!native.asFile.isDirectory) return
    for (name in listOf(CHECK, FORMAT)) {
        tasks.register<ClangFormatTask>(name) {
            group = GROUP
            description = if (name == FORMAT) "修正 C 和 C++ 代码的格式" else "检查 C 和 C++ 代码的格式"
            sources.from(fileTree(native) { include("**/*.c", "**/*.cc", "**/*.h") })
            rules.from(
                rootProject.file(".clang-format"),
                fileTree(native) { include("**/.clang-format", "**/.clang-format-ignore") },
            )
            ndk.set(components.sdkComponents.ndkDirectory)
            fix.set(name == FORMAT)
            marker.set(layout.buildDirectory.file("format/$name.txt"))
            if (name == FORMAT) outputs.upToDateWhen { false }
        }
    }
}

/** 运行 clang-format。用 NDK 里的，本机和 CI 的版本就是同一个：版本不同，排出来的格式也可能不同。 */
abstract class ClangFormatTask @Inject constructor(private val processes: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rules: ConfigurableFileCollection

    @get:Input
    abstract val fix: Property<Boolean>

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @TaskAction
    fun run() {
        // prebuilt 里只有一个文件夹，按运行构建的系统取名
        val prebuilt = ndk.get().asFile.resolve("toolchains/llvm/prebuilt").listFiles().orEmpty()
        val tool = prebuilt.map { it.resolve("bin") }.firstOrNull(File::isDirectory)?.resolve("clang-format")
            ?: throw GradleException("NDK 里没有 clang-format：${ndk.get().asFile}")
        val result = processes.exec {
            executable = tool.path
            args(if (fix.get()) listOf("-i") else listOf("--dry-run", "--Werror"))
            args(sources.files.map { it.path })
            isIgnoreExitValue = true
        }
        if (result.exitValue != 0) throw GradleException(HOW_TO_FIX)
        marker.get().asFile.writeText("ok\n")
    }
}
