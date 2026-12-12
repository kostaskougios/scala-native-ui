package osui.common

/**
 * A web view — `WKWebView` on macOS, a `WebBrowser` control on Windows, a
 * `WebKitGTK` web view on Linux.
 *
 * A web view displays an HTML page: [[html]] is the page's HTML, and writing
 * it replaces the displayed page (the HTML round-trips exactly — the bytes
 * that come back are the bytes that went in).
 *
 * A web view carries no events of its own here: it is the display half of the
 * page, and the page-load completion is an asynchronous, run-loop-driven
 * notification that this bridge's synchronous, run-loop-free test model
 * deliberately leaves out. It has no title: [[UiComponent.text]] is always
 * empty and writing it is ignored.
 */
trait UiWebView extends UiComponent:
  /**
   * The page's HTML. Writing replaces the displayed page; the HTML
   * round-trips exactly.
   */
  def html: String
  def html_=(s: String): Unit
