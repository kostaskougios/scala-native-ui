package osui.ui

import osui.common.CanvasCommand
import osui.common.Rectangle
import osui.common.Rgb
import osui.common.UiCanvas
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.JniBridge

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A custom drawing surface — a self-painting `NSControl` (an `NSView`
 * subclass) on macOS, a custom-painted control on Windows, a `GtkDrawingArea`
 * on Linux.
 *
 * A canvas renders a sequence of [[CanvasCommand]]s: the app supplies the
 * shapes (lines, rectangles and ovals, each with a colour), the toolkit paints
 * them, and [[commands]] reads the sequence back — the commands round-trip
 * exactly. Writing [[commands]] replaces the drawing and schedules a repaint.
 *
 * The commands cross JNI as an encoded byte stream (the [[CanvasCodec]] below
 * owns the format; the native layer keeps the encoded bytes verbatim and parses
 * them to paint), which is why the round-trip is exact: the bytes that come
 * back are the bytes that went in. A canvas carries no events of its own — it
 * is a pure display surface, like a label — and it has no title: [[text]] is
 * always empty and writing it is ignored.
 */
final class Canvas private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiCanvas with DisposableSupport:

  override def id: Long = componentId
  override def accessibilityLabel: String = bridge.nAccessibilityGetLabel(nativeHandle)
  override def accessibilityLabel_=(s: String): Unit = bridge.nAccessibilitySetLabel(nativeHandle, s)
  override def accessibilityRole: String = bridge.nAccessibilityGetRole(nativeHandle)
  override def accessibilityRole_=(s: String): Unit = bridge.nAccessibilitySetRole(nativeHandle, s)

  // --- context menu ---------------------------------------------------------
  // The right-click hook: the attached menu's stored reference plus the one JNI
  // call that installs it on the widget's view. Writing None detaches it.
  @volatile private var contextMenuRef: Option[UiContextMenu] = None
  override def contextMenu: Option[UiContextMenu] = contextMenuRef
  override def contextMenu_=(menu: Option[UiContextMenu]): Unit =
    contextMenuRef = menu
    bridge.nContextMenuAttach(nativeHandle, menu.map(_.nativeHandle).getOrElse(0L))

  // A canvas paints shapes, not text: `text` is always empty, and writing it
  // is ignored (there is no title to set).
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nCanvasIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nCanvasSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nCanvasIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nCanvasSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nCanvasGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nCanvasSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def commands: Seq[CanvasCommand] =
    CanvasCodec.decode(bridge.nCanvasGetCommands(nativeHandle))
  override def commands_=(cmds: Seq[CanvasCommand]): Unit =
    bridge.nCanvasSetCommands(nativeHandle, CanvasCodec.encode(cmds))

object Canvas:
  /**
    * Create a canvas inside `parent`, using the given frame and initial
    * commands (an empty sequence starts with a blank surface).
    *
    * @param commands the drawing commands, in paint order
    */
  def create(
      commands: Seq[CanvasCommand],
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): Canvas =
    val bridge = Ui.nativeBridge
    val handle = bridge.nCanvasCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val canvas = new Canvas(handle, bridge, WidgetIds.next())
    canvas.commands = commands
    canvas

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 320, 240)

/**
 * The canvas commands' wire format, kept in lockstep with the native parser
 * (osui_canvas.m): a stream of fixed-size records — an opcode byte, then the
 * shape's coordinates and colour as native-order IEEE-754 doubles (the
 * transport is same-host, so they are exact), then a filled flag for
 * rect/oval.
 *
 * {{{
 *   0x01 LINE: x1, y1, x2, y2, r, g, b, a              (65 bytes)
 *   0x02 RECT: x, y, w, h, r, g, b, a, filled          (66 bytes)
 *   0x03 OVAL: x, y, w, h, r, g, b, a, filled          (66 bytes)
 * }}}
 *
 * Colour components are [[Rgb]]'s 0.0–1.0 doubles; AppKit gives out-of-range
 * components a defined (extended-sRGB) meaning, so no clamping is needed. A
 * malformed record stops the decode — and the native paint — the same rule on
 * both sides.
 */
private[osui] object CanvasCodec:
  private val OpLine: Byte = 0x01
  private val OpRect: Byte = 0x02
  private val OpOval: Byte = 0x03
  private val Filled: Byte = 1
  private val NotFilled: Byte = 0

  /** The record size of one command, opcode included. */
  private def recordSize(cmd: CanvasCommand): Int = cmd match
    case _: CanvasCommand.Line => 65
    case _: CanvasCommand.Rect => 66
    case _: CanvasCommand.Oval => 66

  def encode(commands: Seq[CanvasCommand]): Array[Byte] =
    val buf = ByteBuffer.allocate(commands.map(recordSize).sum).order(ByteOrder.nativeOrder())
    commands.foreach:
      case CanvasCommand.Line(x1, y1, x2, y2, color) =>
        buf.put(OpLine)
        putShape(buf, x1, y1, x2, y2, color)
      case CanvasCommand.Rect(x, y, width, height, color, filled) =>
        buf.put(OpRect)
        putShape(buf, x, y, width, height, color)
        buf.put(if filled then Filled else NotFilled)
      case CanvasCommand.Oval(x, y, width, height, color, filled) =>
        buf.put(OpOval)
        putShape(buf, x, y, width, height, color)
        buf.put(if filled then Filled else NotFilled)
    buf.array()

  def decode(bytes: Array[Byte]): Seq[CanvasCommand] =
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder())
    val out = Vector.newBuilder[CanvasCommand]
    var ok = true
    while ok && buf.remaining() > 0 do
      val op = buf.get()
      if op == OpLine && buf.remaining() >= 64 then
        val (x1, y1, x2, y2, color) = readShape(buf)
        out += CanvasCommand.Line(x1, y1, x2, y2, color)
      else if (op == OpRect || op == OpOval) && buf.remaining() >= 65 then
        val (x, y, width, height, color) = readShape(buf)
        val filled = buf.get() != 0
        val cmd =
          if op == OpRect then CanvasCommand.Rect(x, y, width, height, color, filled)
          else CanvasCommand.Oval(x, y, width, height, color, filled)
        out += cmd
      else ok = false
    out.result()

  /** The shape's four coordinates, then its colour — eight doubles. */
  private def putShape(
      buf: ByteBuffer,
      x1: Double,
      y1: Double,
      x2: Double,
      y2: Double,
      color: Rgb
  ): Unit =
    buf.putDouble(x1).putDouble(y1).putDouble(x2).putDouble(y2)
    buf.putDouble(color.red).putDouble(color.green).putDouble(color.blue).putDouble(color.alpha)

  /** Reads back [[putShape]]: the four coordinates, then the colour. */
  private def readShape(buf: ByteBuffer): (Double, Double, Double, Double, Rgb) =
    val x1 = buf.getDouble()
    val y1 = buf.getDouble()
    val x2 = buf.getDouble()
    val y2 = buf.getDouble()
    val color = Rgb(buf.getDouble(), buf.getDouble(), buf.getDouble(), buf.getDouble())
    (x1, y1, x2, y2, color)