package osui.ide

/**
 * A view action contributed to View menu. Opening it may create a new view
 * instance; the provider owns constructing that instance.
 */
trait IdeViewProvider:
  /** Stable identifier, unique among the registered view providers. */
  def id: String

  /** The label shown in the View menu. */
  def title: String

  /** Create a new view instance in `window`. */
  def open(host: IdeHost, window: IdeWindow): Unit

  /** Recreate a persisted panel instance, when this provider owns its id. */
  def restorePanel(host: IdeHost, panelId: String): Option[IdePanel] = None
