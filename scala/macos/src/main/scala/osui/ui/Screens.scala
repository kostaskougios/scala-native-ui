package osui.ui

import osui.common.Rectangle

/**
 * The screens — the display surfaces connected to the machine, in the order
 * the toolkit reports them.
 *
 * A screen is an environment fact, not a widget: it is not created, carries
 * no native handle and is never disposed. [[all]] reads the toolkit's report
 * and snapshots it into [[Screen]] values; a screen is identified by what it
 * reports, so two reads of the same screen produce equal values.
 *
 * The native layer reads each screen by its index in the toolkit's
 * enumeration and guards the index (an out-of-range index reads as an empty
 * name, a zero frame, a scale of 1.0 and not-main), so a configuration that
 * changes between reads degrades to None rather than crashing.
 */
object Screens:
  /** Every connected screen, in the order the toolkit reports them. */
  def all: Seq[Screen] =
    val bridge = Ui.nativeBridge
    (0 until bridge.nScreensCount()).flatMap(i => at(i))

  /**
   * The screen at `index` in the enumeration, or None when there is no such
   * screen — the index is out of range, or the configuration changed between
   * reads.
   */
  private[osui] def at(index: Int): Option[Screen] =
    val bridge = Ui.nativeBridge
    if index < 0 || index >= bridge.nScreensCount() then None
    else
      val buf = Array.fill(4)(0)
      bridge.nScreensGetBounds(index, buf)
      Some(
        Screen(
          name = bridge.nScreensGetName(index),
          bounds = Rectangle(buf(0), buf(1), buf(2), buf(3)),
          scaleFactor = bridge.nScreensGetScaleFactor(index),
          isMain = bridge.nScreensIsMain(index)
        )
      )