package osui.macos

import osui.common._

/** macOS top-level window backed by an AppKit `NSWindow`. */
final class MacWindow private (
    private[macos] val nativeHandle: Long,
    private[macos] val bridge: JniBridge
) extends UiWindow {

  private val kids = scala.collection.mutable.ArrayBuffer.empty[UiComponent]

  override def id: Long = nativeHandle
  override def children: Seq[UiComponent] = kids.toSeq

  override def title: String = bridge.nWindowTitle(nativeHandle)
  override def title_=(s: String): Unit = bridge.nWindowSetTitle(nativeHandle, s)

  override def add(child: UiComponent): Unit = kids += child
  override def remove(child: UiComponent): Unit = {
    val idx = kids.indexOf(child)
    if (idx >= 0) kids.remove(idx)
  }

  override def text: String = title
  override def text_=(s: String): Unit = title = s
  override def isEnabled: Boolean = true
  override def setEnabled(enabled: Boolean): Unit = {}
  override def isVisible: Boolean = true
  override def setVisible(visible: Boolean): Unit = {}
  override def bounds: Rectangle = Rectangle(0, 0, 0, 0)
  override def setBounds(r: Rectangle): Unit = {}

  override def open(): Unit = bridge.nWindowOpen(nativeHandle)
  override def close(): Unit = bridge.nWindowClose(nativeHandle)
}

object MacWindow {
  def create(title: String, width: Int, height: Int): MacWindow = {
    val bridge = MacOs.nativeBridge
    val handle = bridge.nWindowCreate(title, 0, 0, width, height)
    new MacWindow(handle, bridge)
  }
}