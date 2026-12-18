package osui.ide

/**
 * A view action contributed to View menu. The provider owns creating or
 * revealing its view in the window selected by the user.
 */
trait IdeViewProvider:
  /** Stable identifier, unique among the registered view providers. */
  def id: String

  /** The label shown in the View menu. */
  def title: String

  /** Create or reveal this view in `window`. */
  def open(host: IdeHost, window: IdeWindow): Unit
