package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.PasswordField
import osui.ui.TextField
import osui.ui.Ui
import osui.ui.Window

/**
 * Password field example — a sign-in form showing the secure input's event
 * handling next to a regular text field.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.PasswordFieldExample"
 * }}}
 *
 * A password field is the secure sibling of [[TextFieldExample]]: the same
 * widget surface and the same text-change event, but every character is
 * rendered as a bullet while the Scala API still reports the real text.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a password field with a placeholder hint.
 * 2. Reacting to every keystroke via `onTextChanged` — used here for a live
 *    length indicator. The value itself is deliberately never echoed back
 *    to the console, since it is a secret.
 * 3. Reading the field from a button's action handler (the classic
 *    "submit reads the input" flow), printing only the length.
 * 4. Clearing the field programmatically, which is deliberately silent so
 *    the length indicator does not report a phantom edit.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object PasswordFieldExample:

  private val WindowWidth  = 520
  private val WindowHeight = 400

  def main(args: Array[String]): Unit =
    println("[PasswordFieldExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Password Field Example", WindowWidth, WindowHeight)

      val heading = Label.create("Password field example", window, Rectangle(40, 340, 440, 28))

      // --- a regular text field for the account name, for contrast ---------
      val userLabel = Label.create("Account", window, Rectangle(40, 292, 90, 24))
      val user = TextField.create(
        "",
        window,
        Rectangle(140, 288, 300, 30),
        placeholder = "account name"
      )

      // --- 1. the secure input ---------------------------------------------
      val secretLabel = Label.create("Password", window, Rectangle(40, 232, 90, 24))
      val secret = PasswordField.create(
        "",
        window,
        Rectangle(140, 228, 300, 30),
        placeholder = "password"
      )

      // --- 2. live length indicator, fed by every text change --------------
      val length = Label.create("0 characters", window, Rectangle(140, 196, 300, 24))
      var edits = 0
      secret.onTextChanged: event =>
        edits += 1
        length.text = s"${event.newValue.length} characters"
        // The value is a secret: only the length is ever reported.
        println(
          s"[PasswordFieldExample] edit #$edits: ${event.newValue.length} characters now"
        )

      // --- 3. a button that reads the form ---------------------------------
      val signIn = Button.create("Sign in", window, Rectangle(40, 130, 140, 40))
      signIn.onAction: event =>
        val account = user.text
        val secretLength = secret.text.length
        println(
          s"[PasswordFieldExample] '${event.actionName}' read the form: " +
            s"account='$account', password=$secretLength chars"
        )

      // --- 4. clear the secret: a programmatic write, so no event ----------
      val clear = Button.create("Clear password", window, Rectangle(200, 130, 170, 40))
      clear.onAction: _ =>
        // Setting `text` from Scala is not a user edit and must not fire a
        // text-change event, so the length indicator above stays truthful.
        secret.text = ""
        println("[PasswordFieldExample] password cleared programmatically (no event expected)")

      val quit = Button.create("Quit", window, Rectangle(390, 130, 90, 40))
      quit.onAction: _ =>
        println("[PasswordFieldExample] closing")
        window.close()

      window.onClose: () =>
        println("[PasswordFieldExample] window closed")
        Ui.requestStop()

      window.open()
      println("[PasswordFieldExample] window open — type in the fields, or close to exit")

    println("[PasswordFieldExample] done")