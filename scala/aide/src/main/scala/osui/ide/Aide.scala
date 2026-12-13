package osui.ide

import osui.ui.Ui

/**
 * The AIDE launcher — the one module that knows about every plugin. Booting
 * the host ([[IdeApp.boot]]) builds the menus and commands and discovers the
 * plugins with `ServiceLoader`; the first window is opened inside the
 * interactive bootstrap, which then pumps the event loop until Quit. Closing
 * the last window does not stop the app — File ▸ New opens another — so the
 * loop only unwinds on Quit (or Cmd-Q), after which the plugins are unloaded.
 *
 * The session ([[Session]]) is the launcher's: it opens the project a command
 * line names, else the one remembered in `~/.aide`, and remembers every
 * project change back to that file. The core host knows nothing of it, so a
 * bare boot (a test, a plugin host) touches no session file.
 *
 * Run it with `sbt aide/run`; the JVM must carry `-XstartOnFirstThread` (the
 * build sets it), because AppKit's event loop runs on the process main thread.
 */
object Aide:
  def main(args: Array[String]): Unit =
    var app: IdeApp = null
    try
      Ui.runAppInteractive:
        app = IdeApp.boot()
        app.openWindow()
        Session.start(app, args.toSeq)
    finally
      if app != null then app.shutdown()