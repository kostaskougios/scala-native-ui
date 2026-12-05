package osui.examples

import osui.common.Rectangle
import osui.ui.{Button, Label, TextField, Ui, Window}

/**
 * Text field example — a single-line input driven by, and driving, other
 * widgets to show event handling in both directions.
 *
 * Run with:
 {{{
   sbt "examples/runMain osui.examples.TextFieldExample"
 }}}
 *
 * A text field is the interactive counterpart of [[LabelExample]]: instead of
 * being written to by other widgets, it *reports* its own changes.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating an editable text field with a placeholder hint.
 * 2. Reacting to every keystroke via `onTextChanged`, which carries both the
 *    old and the new value — used here for a live character counter.
 * 3. Reading the field from a button's action handler (the classic
 *    "submit reads the input" flow).
 * 4. Making the field read-only (`setEditable(false)`) mid-session.
 * 5. Clearing the field programmatically, which is deliberately silent so the
 *    counter does not report a phantom edit.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object TextFieldExample {

   private val WindowWidth  = 520
   private val WindowHeight = 380

   def main(args: Array[String]): Unit = {
     println("[TextFieldExample] starting native application...")

     Ui.runAppInteractive {
       val window = Window.create("Text Field Example", WindowWidth, WindowHeight)

       val heading = Label.create("Text field example", window, Rectangle(40, 320, 440, 28))

       // --- 1. an editable input with a placeholder -------------------------
       val input = TextField.create(
         "",
         window,
         Rectangle(40, 250, 300, 30),
         placeholder = "Type something..."
       )

       // --- 2. live character counter, fed by every text change --------------
       val counter = Label.create("0 characters", window, Rectangle(360, 255, 140, 24))
       var edits = 0
       input.onTextChanged { event =>
         edits += 1
         counter.text = s"${event.newValue.length} characters"
         println(
           s"[TextFieldExample] edit #$edits: '${event.oldValue}' -> '${event.newValue}'"
         )
       }

       // --- 3. a button that reads the field ---------------------------------
       val submit = Button.create("Submit", window, Rectangle(40, 180, 140, 40))
       var lastSubmit = "<nothing submitted yet>"
       submit.onAction { event =>
         val typed = input.text
         lastSubmit = typed
         println(s"[TextFieldExample] '${event.actionName}' read the field: '$typed'")
       }

       // --- 4. clear the field: a programmatic write, so no event ------------
       val clear = Button.create("Clear", window, Rectangle(200, 180, 120, 40))
       clear.onAction { _ =>
         // Setting `text` from Scala is not a user edit and must not fire a
         // text-change event, so the counter above stays truthful.
         input.text = ""
         println("[TextFieldExample] field cleared programmatically (no event expected)")
       }

       // --- 5. make the field read-only, then writable again -----------------
       var readOnly = false
       val lockButton = Button.create("Make Read-only", window, Rectangle(40, 110, 170, 40))
       lockButton.onAction { event =>
         readOnly = !readOnly
         input.setEditable(!readOnly)
         lockButton.text = if (readOnly) "Make Editable" else "Make Read-only"
         println(
           s"[TextFieldExample] '${event.actionName}' -> editable=${input.isEditable}"
         )
       }

       val status = Label.create("status: ready", window, Rectangle(230, 115, 270, 24))
       status.text = s"status: ${if (input.isEditable) "editable" else "read-only"}"

       val quit = Button.create("Quit", window, Rectangle(380, 110, 120, 40))
       quit.onAction { _ =>
         println(s"[TextFieldExample] closing; last submit was '$lastSubmit'")
         window.close()
       }

       window.onClose { () =>
         println("[TextFieldExample] window closed")
         Ui.requestStop()
       }

       window.open()
       println("[TextFieldExample] window open — type in the field, or close to exit")
     }

     println("[TextFieldExample] done")
   }
}