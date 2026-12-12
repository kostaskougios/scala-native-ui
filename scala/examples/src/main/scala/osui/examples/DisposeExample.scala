package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Panel
import osui.ui.Timer
import osui.ui.Ui
import osui.ui.Window

/**
 * Disposal example — releasing the native resources a component holds: every
 * widget carries a native handle (an AppKit object) that is created on demand
 * and, until [[dispose]], never released. `dispose()` removes the component's
 * callback registrations (so no event can fire again), releases the native
 * object, and leaves the component inert — [[isDisposed]] is `true`, every
 * method is a no-op, and disposing twice is a no-op.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.DisposeExample"
 * }}}
 *
 * What it demonstrates
 * --------------------
 * 1. Disposing a single widget (the label): it disappears and its handle is
 *    released; a second dispose does nothing.
 * 2. The disposal cascade: a panel disposes its children first, then itself —
 *    releasing the parent first would leave the children's views pointing at a
 *    released superview.
 * 3. Disposing a headless timer: its dispatch source is cancelled, so the ticks
 *    stop.
 * 4. Disposing the window itself once the event loop has ended: the window
 *    releases its content view and everything still in it, and the cascade
 *    disposes every child that is still alive. This is the safe moment to
 *    dispose a top-level window — no event is in flight.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object DisposeExample:

  private val WindowWidth  = 480
  private val WindowHeight = 360

  def main(args: Array[String]): Unit =
    println("[DisposeExample] starting native application...")

    // Captured so the window can be disposed once the event loop has ended.
    var window: Window = null
    var titleLabel: Label = null
    var quitButton: Button = null

    Ui.runAppInteractive:
      window = Window.create("Dispose Example", WindowWidth, WindowHeight)

      titleLabel = Label.create("Dispose example", window, Rectangle(40, 300, 400, 28))

      // --- a label to dispose of directly --------------------------------------
      val victim = Label.create("I will be disposed", window, Rectangle(40, 250, 400, 24))

      // --- a panel with children, to dispose of by cascade ----------------------
      val panel = Panel.create(window, Rectangle(40, 150, 400, 80))
      val panelChild1 = Label.create("child one", panel, Rectangle(10, 40, 180, 24))
      val panelChild2 = Label.create("child two", panel, Rectangle(200, 40, 180, 24))
      panel.add(panelChild1)
      panel.add(panelChild2)

      // --- a headless timer to dispose of ---------------------------------------
      val timer = Timer.create(500)
      // The tick fires on the timer's own dispatch queue, not the UI thread, so
      // the listener only prints (safe from any thread).
      timer.onTick: _ =>
        println("[DisposeExample] tick")

      // --- dispose buttons -------------------------------------------------------
      val disposeLabel = Button.create("Dispose the label", window, Rectangle(40, 90, 180, 36))
      disposeLabel.onAction: _ =>
        victim.dispose()
        println(s"[DisposeExample] label disposed (isDisposed = ${victim.isDisposed})")

      val disposePanel = Button.create("Dispose the panel", window, Rectangle(240, 90, 180, 36))
      disposePanel.onAction: _ =>
        panel.dispose()
        println(
          s"[DisposeExample] panel disposed; its children disposed: " +
            s"${panelChild1.isDisposed}, ${panelChild2.isDisposed}"
        )

      val disposeTimer = Button.create("Dispose the timer", window, Rectangle(40, 40, 180, 36))
      disposeTimer.onAction: _ =>
        timer.dispose()
        println(s"[DisposeExample] timer disposed (isDisposed = ${timer.isDisposed})")

      quitButton = Button.create("Quit", window, Rectangle(340, 40, 100, 36))
      quitButton.onAction: _ =>
        println("[DisposeExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[DisposeExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[DisposeExample] window open — dispose the label, the panel or the timer, " +
          "then quit; the window itself is disposed after the loop ends"
      )

    // The event loop has ended and no event is in flight: this is the safe
    // moment to dispose a top-level window. Disposing it cascades — every child
    // that is still alive is disposed first, then the window releases its
    // content view and everything in it.
    if window != null then
      window.dispose()
      println(
        s"[DisposeExample] window disposed (isDisposed = ${window.isDisposed}); " +
          s"children disposed by the cascade: title ${titleLabel.isDisposed}, " +
          s"quit button ${quitButton.isDisposed}"
      )

    println("[DisposeExample] done")