package osui.ide

import osui.ui.Ui

import java.io.ByteArrayOutputStream

/**
 * The AIDE launcher — the one module that knows about every plugin. Booting
 * the host ([[IdeApp.boot]]) builds the menus and commands and discovers the
 * plugins with `ServiceLoader`; the first window is opened inside the
 * interactive bootstrap, which then pumps the event loop until Quit. Closing
 * the last window does not stop the app — File ▸ New opens another — so the
 * loop only unwinds on Quit (or Cmd-Q), after which the plugins are unloaded.
 *
 * The session ([[Session]]) is the launcher's: it opens the project a command
 * line names, else the one remembered in `~/.aide`, restores the saved window
 * workspace, and saves it again on quit. The core host knows nothing of it, so
 * a bare boot (a test, a plugin host) touches no session file.
 *
 * Run it with `sbt aide/run`; the JVM must carry `-XstartOnFirstThread` (the
 * build sets it), because AppKit's event loop runs on the process main thread.
 */
object Aide:
  /** The app's identity: the icon the launcher carries. Loaded from the
    * classpath and set once at boot — AppKit keeps it in the dock tile, the
    * window icon and the menu bar.
    */
  private def setAppIcon(): Unit =
    try
      val stream = getClass.getResourceAsStream("/aide-icon.png")
      if stream != null then
        val out = new ByteArrayOutputStream()
        val buf = new Array[Byte](4096)
        var n = stream.read(buf)
        while n > 0 do
          out.write(buf, 0, n)
          n = stream.read(buf)
        stream.close()
        Ui.setAppIcon(out.toByteArray)
    catch case _: Throwable => ()

  def main(args: Array[String]): Unit =
    var app: IdeApp = null
    try
      Ui.runAppInteractive:
        setAppIcon()
        app = IdeApp.boot()
        Session.start(app, args.toSeq)
    finally
      if app != null then
        Session.saveWindowLayout(app)
        app.shutdown()