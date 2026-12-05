package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Ui
import osui.ui.Window

/**
 * Button example — a window with two push buttons demonstrating creation,
 * rendering and action-event handling.
 *
 * Run with:
 {{{
   sbt "examples/run"
 }}}
 *
 * Note the API is OS-neutral: `osui.ui.{Ui, Window, Button}` compile unchanged
 * against the macOS, Windows or Linux module.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a top-level window and showing it on screen.
 * 2. Placing two buttons at explicit positions/sizes inside the window.
 * 3. Registering Scala listeners for native click events (`onAction`).
 * 4. Mutating button state in response to events: retitle, enable/disable,
 *    show/hide — the classic "submit disables itself after one click" flow.
 * 5. Running the native event loop until the user closes the window.
 *
 * Note the AppKit coordinate system: the origin is the **bottom-left** corner,
 * so `y` grows upwards.
 */
object ButtonExample {

   private val WindowWidth  = 420
   private val WindowHeight = 240

   def main(args: Array[String]): Unit = {
     println("[ButtonExample] starting native application...")

     Ui.runAppInteractive {
       val window = Window.create("Button Example", WindowWidth, WindowHeight)

       // --- submit button ----------------------------------------------------
       val submit = Button.create("Submit", window, Rectangle(40, 130, 150, 40))
       submit.onAction { event =>
         println(s"[ButtonExample] '${event.actionName}' clicked (componentId=${event.componentId})")
         // Retitle to echo the click, then disable — fire-once behaviour.
         submit.text = "Submitted"
         submit.setEnabled(false)
         println("[ButtonExample] submit is now disabled")
       }

       // --- toggle button ----------------------------------------------------
       val toggle = Button.create("Toggle Submit", window, Rectangle(210, 130, 170, 40))
       toggle.onAction { event =>
         val next = !submit.isEnabled
         submit.setEnabled(next)
         submit.setVisible(next)
         println(s"[ButtonExample] '${event.actionName}' clicked -> submit enabled=$next")
       }

       // --- quitting through the UI: a third button that closes the window ---
       val quit = Button.create("Quit", window, Rectangle(40, 60, 150, 40))
       quit.onAction { _ =>
         println("[ButtonExample] Quit clicked, closing window")
         window.close()
       }

       // Stop the event loop when the user closes the window any way
       // (close button, ⌘W, or the Quit button above).
       window.onClose { () =>
         println("[ButtonExample] window closed")
         Ui.requestStop()
       }

       window.open()
       println("[ButtonExample] window open — click a button, or close the window to exit")
     }

     println("[ButtonExample] done")
   }
}