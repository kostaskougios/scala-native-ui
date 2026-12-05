package osui.examples

import osui.common.{Alignment, Rectangle}
import osui.ui.{Button, Label, Ui, Window}

import java.util.concurrent.atomic.AtomicInteger

/**
 * Label example — static text driven by button events.
 *
 * Run with:
 {{{
   sbt "examples/runMain osui.examples.LabelExample"
 }}}
 *
 * Labels have no events of their own; they are the display half of a
 * controller/view pair, so every label on screen is written from a button's
 * action handler.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a plain label and reading/writing its text.
 * 2. A live counter label updated from a button's action event.
 * 3. Horizontal alignment (`Alignment.Start/Center/End`).
 * 4. A multi-line, word-wrapping label (`maxLines = 0` means unlimited).
 * 5. Enabling/disabling and hiding/showing a label in response to events.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object LabelExample {

   private val WindowWidth  = 520
   private val WindowHeight = 420

   def main(args: Array[String]): Unit = {
     println("[LabelExample] starting native application...")

     Ui.runAppInteractive {
       val window = Window.create("Label Example", WindowWidth, WindowHeight)

       // --- 1. plain static text ---------------------------------------------
       val heading = Label.create(
         "Label example",
         window,
         Rectangle(40, 340, 440, 28),
         Alignment.Center
       )
       println(s"[LabelExample] heading alignment = ${heading.alignment}")

       // --- 2. live counter label --------------------------------------------
       val counterLabel = Label.create("0 clicks", window, Rectangle(200, 250, 160, 24))
       val clicks = new AtomicInteger(0)

       val increment = Button.create("Increment", window, Rectangle(40, 190, 140, 40))
       increment.onAction { event =>
         val n = clicks.incrementAndGet()
         counterLabel.text = s"$n click${if (n == 1) "" else "s"}"
         println(s"[LabelExample] '${event.actionName}' -> label now '${counterLabel.text}'")
       }

       // --- 3. alignment switching --------------------------------------------
       val alignLabel = Label.create("left aligned", window, Rectangle(40, 130, 440, 24))
       var aligned = false
       val alignButton = Button.create("Toggle Alignment", window, Rectangle(40, 70, 170, 40))
       alignButton.onAction { _ =>
         aligned = !aligned
         alignLabel.alignment = if (aligned) Alignment.Center else Alignment.Start
         println(s"[LabelExample] alignment -> ${alignLabel.alignment}")
       }

       // --- 4. multi-line word-wrapping label ----------------------------------
       val body = Label.create(
         "This label has no line limit: set maxLines to 0 and the text wraps onto as many lines as it needs.",
         window,
         Rectangle(40, 20, 440, 60)
       )
       body.maxLines = 0
       println(s"[LabelExample] body isMultiline = ${body.isMultiline} (maxLines=${body.maxLines})")

       // --- 5. enable / visibility driven from the counter ---------------------
       val statusLabel = Label.create("status: idle", window, Rectangle(200, 190, 200, 24))
       increment.onAction { _ =>
         val active = clicks.get() > 0
         statusLabel.setEnabled(active)
         statusLabel.text = if (active) "status: active" else "status: idle"
       }

       val quit = Button.create("Quit", window, Rectangle(360, 70, 120, 40))
       quit.onAction { _ =>
         println("[LabelExample] Quit clicked, closing window")
         window.close()
       }

       window.onClose { () =>
         println("[LabelExample] window closed")
         Ui.requestStop()
       }

       window.open()
       println("[LabelExample] window open — click a button, or close the window to exit")
     }

     println("[LabelExample] done")
   }
}