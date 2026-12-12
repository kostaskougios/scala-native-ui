package osui.ui

import osui.common.Rectangle
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiWebView
import osui.common.WidgetIds
import osui.macos.JniBridge

/**
 * A web view — `WKWebView` on macOS, a `WebBrowser` control on Windows, a
 * `WebKitGTK` web view on Linux.
 *
 * A web view displays an HTML page: [[html]] is the page's HTML, and writing
 * it replaces the displayed page (the HTML round-trips exactly — the string
 * that comes back is the string that went in, since the native layer keeps the
 * original verbatim; WebKit exposes no synchronous "current HTML" accessor).
 *
 * Writing the HTML also tells WebKit to load the page. In a running app
 * WebKit then renders it via its own deferred, run-loop-driven machinery; under
 * the test JVM (no run loop) the load is simply queued and never proceeds,
 * which is safe — the value round-trip does not depend on it.
 *
 * A web view carries no events of its own here: it is the display half of the
 * page, and the page-load completion is an asynchronous, run-loop-driven
 * notification that this bridge's synchronous, run-loop-free test model
 * deliberately leaves out. It has no title: [[text]] is always empty and
 * writing it is ignored.
 */
final class WebView private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiWebView with DisposableSupport:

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

  // A web view displays a page, not text: `text` is always empty, and writing
  // it is ignored (there is no title to set).
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nWebViewIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nWebViewSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nWebViewIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nWebViewSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nWebViewGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nWebViewSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def html: String = bridge.nWebViewGetHtml(nativeHandle)
  override def html_=(s: String): Unit = bridge.nWebViewSetHtml(nativeHandle, s)

object WebView:
  /**
    * Create a web view inside `parent`, using the given frame and initial HTML
    * (an empty string starts with a blank page).
    *
    * @param html the page's HTML
    */
  def create(
      html: String,
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): WebView =
    val bridge = Ui.nativeBridge
    val handle = bridge.nWebViewCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val webView = new WebView(handle, bridge, WidgetIds.next())
    webView.html = html
    webView

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 480, 360)