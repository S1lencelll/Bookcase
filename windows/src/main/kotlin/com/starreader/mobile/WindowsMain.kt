package com.starreader.mobile

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import org.jetbrains.skia.Image
import java.awt.Dimension
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.*
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.Closeable
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.*
import java.util.Locale
import java.util.UUID
import javax.swing.JOptionPane
import javax.swing.UIManager
import kotlin.io.path.*
import kotlin.math.min

/** One writer per library. A second launch posts only local files to this user's inbox.
 * Atomic renames prevent the primary instance reading an unfinished message. */
internal class DesktopInstance(private val home: Path) : Closeable {
    private val mailbox = home.resolve("open")
    private val channel: FileChannel
    val primary: Boolean
    init {
        Files.createDirectories(mailbox)
        channel = FileChannel.open(home.resolve("desktop.lock"),StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        primary = try { channel.tryLock() != null } catch (_: OverlappingFileLockException) { false }
    }
    fun dispatch(files: List<Path>) {
        val name = UUID.randomUUID().toString()
        val pending = mailbox.resolve("$name.pending")
        Files.writeString(pending,codec.encodeToString(files.take(1000).map { it.toAbsolutePath().toString() }))
        Files.move(pending,mailbox.resolve("$name.json"),StandardCopyOption.ATOMIC_MOVE)
    }
    fun messages(): List<List<Path>> = Files.newDirectoryStream(mailbox,"*.json").use { stream ->
        stream.take(10).mapNotNull { file ->
            runCatching {
                if (Files.size(file) > 4L shl 20 || Files.isSymbolicLink(file)) return@runCatching null
                val names = codec.decodeFromString<List<String>>(Files.readString(file))
                names.take(1000).map { Path.of(it) }.filter { it.isAbsolute }
            }.getOrNull().also { Files.deleteIfExists(file) }
        }
    }
    override fun close() = channel.close()
}

internal fun resolveMedia(): Path {
    val executable = System.getProperty("jpackage.app-path")
    return if (!executable.isNullOrBlank()) Path.of(executable).parent.resolve("app/media")
    else Path.of(System.getProperty("starreader.media","build/windows/media")).toAbsolutePath()
}

internal fun defaultHome(): Path = System.getenv("STARREADER_HOME")?.takeIf { it.isNotBlank() }?.let { Path.of(it) }
    ?: Path.of(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "StarReader", "Data")

internal fun dropOnWindow(frame: Frame, p: DesktopPlatform) = DropTarget(frame, DnDConstants.ACTION_COPY,
    object : DropTargetAdapter() {
        override fun dragEnter(event: DropTargetDragEvent) {
            if (!event.isDataFlavorSupported(DataFlavor.javaFileListFlavor) || p.closing || p.state.loading) {
                event.rejectDrag()
            } else { p.dropping = true; event.acceptDrag(DnDConstants.ACTION_COPY) }
        }
        override fun dragExit(event: DropTargetEvent) { p.dropping = false }
        override fun drop(event: DropTargetDropEvent) {
            p.dropping = false
            if (!event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) { event.rejectDrop(); return }
            event.acceptDrop(DnDConstants.ACTION_COPY)
            val files = runCatching {
                (event.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*>)
                    .filterIsInstance<File>().map { it.toPath() }
            }.getOrDefault(emptyList())
            event.dropComplete(files.isNotEmpty())
            if (files.isNotEmpty()) p.importPaths(files)
        }
    }, true)

internal fun previewKey(event: KeyEvent, p: DesktopPlatform, toggleFull: () -> Unit, full: Boolean): Boolean {
    if (event.type != KeyEventType.KeyDown || p.state.loading || p.closing || p.modal || p.help
        || p.scan != null || p.report != null || p.state.importing != null) return false
    val ctrl = event.isCtrlPressed && !event.isAltPressed
    when {
        event.key == Key.F11 -> toggleFull()
        event.key == Key.F1 -> p.help = true
        ctrl && event.key == Key.O -> p.scope.launch { p.importDialog(if (event.isShiftPressed) "folder" else "") }
        ctrl && event.key == Key.K || ctrl && event.key == Key.F && !p.reading -> {
            p.navigate(Panel.SHELF); p.searchSignal++
        }
        ctrl && event.key == Key.W && p.reading -> p.closeBook()
        event.key == Key.Escape && full -> toggleFull()
        !ctrl && p.focusedControl != null && event.key in setOf(
            Key.PageUp, Key.PageDown, Key.DirectionLeft, Key.DirectionRight, Key.MoveHome, Key.MoveEnd, Key.Spacebar
        ) -> return false
        p.keyHandler?.invoke(event) == true -> Unit
        event.key == Key.Escape && p.focusMode -> p.focusMode = false
        event.key == Key.Escape && p.reading -> p.closeBook()
        event.key == Key.Escape && p.state.page.ordinal >= 5 -> p.state.back()
        else -> return false
    }
    return true
}

fun main(args: Array<String>) {
    Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
    System.setProperty("file.encoding","UTF-8")
    System.setProperty("sun.awt.noerasebackground","true")
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val home = defaultHome().toAbsolutePath().normalize()
    val paths = args.mapNotNull { runCatching { Path.of(it).toAbsolutePath().normalize() }.getOrNull() }
        .filter { Files.isRegularFile(it) || Files.isDirectory(it) }
    try {
        DesktopInstance(home).use { gate ->
            if (!gate.primary) { gate.dispatch(paths); return }
            val io = CoroutineScope(SupervisorJob() + Dispatchers.Main)
            val media = resolveMedia()
            val p = DesktopPlatform(home,media,io)
            val a = p.state
            val icon = BitmapPainter(Image.makeFromEncoded(Files.readAllBytes(media.resolve("ic_launcher_round.png"))).toComposeImageBitmap())
            val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
            val frameWidth = min(1312,(screen.width * .90f).toInt())
            val frameHeight = min(874,(screen.height * .92f).toInt())
            try {
                application(exitProcessOnExit = false) {
                    val win = rememberWindowState(
                        width = frameWidth.dp, height = frameHeight.dp,
                        position = WindowPosition.Aligned(androidx.compose.ui.Alignment.Center)
                    )
                    var previous by remember { mutableStateOf(WindowPlacement.Floating) }
                    fun full() {
                        if (win.placement == WindowPlacement.Fullscreen) win.placement = previous
                        else { previous = win.placement; win.placement = WindowPlacement.Fullscreen }
                    }
                    fun exit(force: Boolean = false) {
                        if (p.closing) return
                        p.closing = true
                        io.launch {
                            if (force || runCatching { p.finish() }.getOrDefault(false)) {
                                javax.swing.SwingUtilities.invokeLater { exitApplication() }
                            } else {
                                p.closing = false
                                p.saveError = true
                            }
                        }
                    }
                    Window(onCloseRequest = { exit() }, title = "星阅   ·   " +
                        (a.reader?.let { a.data.book(it.id)?.title } ?: p.pdf?.let { a.data.book(it.id)?.title } ?: "Windows"),
                        state = win, icon = icon,
                        onPreviewKeyEvent = { previewKey(it,p,::full,win.placement == WindowPlacement.Fullscreen) }
                    ) {
                        DisposableEffect(window) {
                            p.owner = window
                            window.minimumSize = Dimension(min(760,screen.width),min(534,screen.height))
                            val drop = dropOnWindow(window,p)
                            val events = object : WindowAdapter() {
                                override fun windowIconified(e: WindowEvent) = scene(false)
                                override fun windowDeiconified(e: WindowEvent) = scene(true)
                                override fun windowDeactivated(e: WindowEvent) {
                                    if (a.page == Panel.BEAT) a.audio.beatPaused = true
                                }
                                fun scene(active: Boolean) {
                                    p.bridge.post("scene",json("active" to active).toString())
                                }
                            }
                            window.addWindowListener(events)
                            onDispose {
                                window.removeWindowListener(events)
                                window.dropTarget = null; drop.isActive = false; p.owner = null
                            }
                        }
                        LaunchedEffect(a) { a.start() }
                        LaunchedEffect(a.loading) {
                            if (a.loading || a.fatal.isNotBlank()) return@LaunchedEffect
                            if (paths.isNotEmpty()) p.importPaths(paths, openAfter=true)
                            while (isActive) {
                                delay(650)
                                if (p.closing || p.imports?.isActive == true || p.scan != null || a.importing != null) continue
                                val incoming = withContext(Dispatchers.IO) { runCatching { gate.messages() }.getOrDefault(emptyList()) }
                                if (incoming.isNotEmpty()) {
                                    win.isMinimized = false
                                    window.toFront()
                                    window.requestFocus()
                                    p.importPaths(incoming.flatten(),openAfter=true)
                                }
                            }
                        }
                        DesktopRoot(p,::full,win.placement == WindowPlacement.Fullscreen) { exit(it) }
                    }
                }
            } finally { io.cancel(); p.native.close() }
        }
    } catch (e: Throwable) {
        // No URLs, file names, request data or credentials in the startup failure report.
        runCatching {
            Files.createDirectories(home)
            Files.writeString(home.resolve("startup-error.txt"), generateSequence(e) { it.cause }
                .joinToString("\n") { err -> err.javaClass.name + "\n" + err.stackTrace.take(24).joinToString("\n") })
        }
        JOptionPane.showMessageDialog(null, "无法打开星阅，请检查安装是否完整、数据目录是否可写。\n$home", "星阅", JOptionPane.ERROR_MESSAGE)
    }
}
