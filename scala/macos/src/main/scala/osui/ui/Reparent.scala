package osui.ui

import osui.common.UiComponent
import osui.common.UiContainer

/**
 * Moving a widget to another container or window after it was created.
 *
 * The container APIs that adopt existing widgets — [[Stack.add]], the split
 * pane's add / remove — reparent natively and keep their own child lists in
 * step, so moving a panel between them needs nothing from here. [[moveTo]] is
 * the general escape hatch for the rest: it reparents the widget into any
 * container or window natively (detach from the old parent, re-attach under
 * the new one).
 *
 * The reparent is native only: the Scala-side child bookkeeping of the old and
 * new parents is the caller's concern — remove the widget from the old
 * parent's list and add it to the new one's if the containers keep one.
 */
object Reparent:
  /**
   * Move `component` to `parent` — another container or a window — detaching
   * it from whatever parent holds it now. A component or parent that is not a
   * native view (a menu, an alert) cannot be moved; the call is a no-op for
   * those.
   */
  def moveTo(component: UiComponent, parent: UiContainer): Unit =
    Ui.nativeBridge.nViewReparent(component.nativeHandle, parent.nativeHandle)