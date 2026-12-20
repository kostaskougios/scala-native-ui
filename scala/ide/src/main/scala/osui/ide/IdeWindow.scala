package osui.ide

import osui.common.Rectangle
import osui.common.SplitOrientation
import osui.common.UiComponent
import osui.ui.Autoresize
import osui.ui.FileChooser
import osui.ui.FolderChooser
import osui.ui.Label
import osui.ui.Panel
import osui.ui.SaveChooser
import osui.ui.SplitPane
import osui.ui.Stack
import osui.ui.TabStrip
import osui.ui.Window

import scala.collection.mutable

/**
 * An AIDE window whose content is a recursive tree of split panes. Each leaf
 * can host panel views and an editor view; surfaces can be moved to any leaf.
 */
final class IdeWindow private[ide] (
    val window: Window,
    private[ide] val app: IdeApp,
    val id: Long,
    initialPaneCount: Int = 2
):
  require(initialPaneCount >= 1, "a window must have at least one pane")

  private sealed trait LayoutNode:
    def component: UiComponent

  private final case class PaneNode(pane: WorkspacePane) extends LayoutNode:
    override def component: UiComponent = pane.component

  private final class SplitNode(val split: SplitPane, var children: Vector[LayoutNode])
      extends LayoutNode:
    override def component: UiComponent = split

  /** The root split fills the window; nested splits replace individual leaves. */
  private[ide] val split: SplitPane =
    val root = SplitPane.create(window, IdeWindow.SplitArea, SplitOrientation.Horizontal)
    Autoresize.set(root, Autoresize.WidthSizable | Autoresize.HeightSizable)
    root

  private val rootNode = new SplitNode(split, Vector.empty)
  private val paneList = mutable.ArrayBuffer.empty[WorkspacePane]
  private var activePaneRef: WorkspacePane = null
  private var panelsOnly = false
  private lazy val hiddenEditorPane =
    val pane = Panel.create(window, IdeWindow.ChooserArea)
    pane.setVisible(false)
    pane

  private def createPaneComponent(parent: SplitPane, bounds: Rectangle): Panel =
    val component = Panel.create(parent, bounds)
    parent.add(component)
    component

  private def wrapPane(component: Panel): WorkspacePane =
    val pane = new WorkspacePane(this, component)
    paneList += pane
    pane

  private val initialPanelComponent = createPaneComponent(split, IdeWindow.LeftPaneArea)
  private val initialEditorComponent =
    if initialPaneCount > 1 then
      Some(createPaneComponent(split, IdeWindow.RightPaneArea))
    else None
  if initialPaneCount > 1 then split.dividerPosition = IdeWindow.LeftPaneArea.width

  private var initialPanelPane =
    val pane = wrapPane(initialPanelComponent)
    rootNode.children :+= PaneNode(pane)
    pane

  private var initialEditorPane =
    initialEditorComponent.map: component =>
      val pane = wrapPane(component)
      rootNode.children :+= PaneNode(pane)
      pane

  initialPanelPane.ensurePanelGroup()
  initialEditorPane.foreach(_.ensureEditorTabs())
  private var primaryEditorPane = initialEditorPane
  if initialPaneCount > 1 then split.dividerPosition = IdeWindow.LeftPaneArea.width
  initialPanelPane.retile()
  initialEditorPane.foreach(_.retile())
  if activePaneRef == null then activePaneRef = initialEditorPane.getOrElse(initialPanelPane)
  paneList.foreach(pane => pane.setActive(pane eq activePaneRef))

  private val baseTitle: String = window.title

  // The hidden choosers the menu commands drive; their picks route to the
  // host, which does the actual work (open a file, set the project, save as).
  val fileChooser: FileChooser = FileChooser.create(window, IdeWindow.ChooserArea)
  val folderChooser: FolderChooser = FolderChooser.create(window, IdeWindow.ChooserArea)
  val saveChooser: SaveChooser = SaveChooser.create(window, IdeWindow.ChooserArea)

  fileChooser.setVisible(false)
  folderChooser.setVisible(false)
  saveChooser.setVisible(false)

  fileChooser.onFileChosen(e => app.fileChosen(this, e.path))
  folderChooser.onFileChosen(e => app.projectChosen(this, e.path))
  saveChooser.onFileChosen(e => app.saveAsChosen(this, e.path))

  window.onClose(() => app.windowClosed(this))
  window.onDrop((payload, x, y) => app.panelDropped(this, payload, x, y))

  /** All leaf panes in tree order. */
  private[ide] def panes: Seq[WorkspacePane] = paneList.toSeq

  /** Capture the complete recursive pane layout and its view state. */
  private[ide] def workspaceSnapshot: IdeApp.WorkspaceNode =
    def snapshot(node: LayoutNode): IdeApp.WorkspaceNode = node match
      case PaneNode(pane) =>
        val group = pane.panelGroup
        val tabs = pane.editorTabs.map: editorTabs =>
          IdeApp.WorkspaceEditorGroup(
            editorTabs.editors.map(editorSnapshot),
            editorTabs.strip.selectedIndex
          )
        IdeApp.WorkspacePaneLayout(
          group.toSeq.flatMap(_.panels).map(_.id),
          group.map(_.selectedPanelIndex).getOrElse(-1),
          pane.hasPanelGroup,
          tabs,
          pane.selectedView,
          pane eq activePane
        )
      case branch: SplitNode =>
        IdeApp.WorkspaceSplit(
          branch.split.orientation,
          branch.split.dividerPosition,
          branch.children.map(snapshot)
        )
    snapshot(rootNode)

  private def editorSnapshot(editor: FileEditor): IdeApp.WindowTab =
    IdeApp.WindowTab(
      editor.path.map(_.toString),
      if editor.path.isEmpty || editor.isDirty then Some(editor.text) else None,
      editor.isDirty
    )

  /** Rebuild the split tree before restoring its panes' panel/editor state. */
  private[ide] def restoreWorkspace(node: IdeApp.WorkspaceNode): Seq[WorkspacePane] =
    rootNode.children.foreach: child =>
      split.remove(child.component)
      child.component.dispose()
    paneList.clear()
    rootNode.children = Vector.empty

    def build(
        layout: IdeApp.WorkspaceNode,
        parent: SplitPane,
        bounds: Rectangle
    ): LayoutNode = layout match
      case _: IdeApp.WorkspacePaneLayout =>
        PaneNode(wrapPane(createPaneComponent(parent, bounds)))
      case splitLayout: IdeApp.WorkspaceSplit =>
        require(splitLayout.children.nonEmpty, "a saved split must have at least one child")
        val nested = SplitPane.create(parent, bounds, splitLayout.orientation)
        parent.add(nested)
        val childBounds = Rectangle(0, 0, math.max(1, bounds.width), math.max(1, bounds.height))
        val children = splitLayout.children.map(build(_, nested, childBounds)).toVector
        nested.dividerPosition = splitLayout.dividerPosition
        new SplitNode(nested, children)

    node match
      case root: IdeApp.WorkspaceSplit =>
        require(root.orientation == split.orientation, "saved root split orientation is unsupported")
        rootNode.children = root.children.map(build(_, split, IdeWindow.SplitArea)).toVector
        split.dividerPosition = root.dividerPosition
      case pane =>
        rootNode.children = Vector(build(pane, split, IdeWindow.SplitArea))

    initialPanelPane = paneList.head
    initialEditorPane = None
    primaryEditorPane = None
    activePaneRef = paneList.head
    paneList.foreach(pane => pane.setActive(pane eq activePaneRef))
    paneList.foreach(_.retile())
    paneList.toSeq

  /** Restore per-pane editor and panel view groups after their contents move in. */
  private[ide] def restorePaneViewState(
      pane: WorkspacePane,
      layout: IdeApp.WorkspacePaneLayout
  ): Unit =
    if layout.hasPanelGroup || layout.panelIds.nonEmpty then pane.ensurePanelGroup()
    layout.editor.foreach(_ => pane.ensureEditorTabs())
    layout.editor.foreach: editorLayout =>
      val tabs = pane.ensureEditorTabs()
      editorLayout.tabs.foreach: tab =>
        val editor = tab.path match
          case Some(path) =>
            val opened = tabs.openOrFocus(java.nio.file.Paths.get(path))
            if opened.path.isDefined then Some(opened) else None
          case None => Some(tabs.openNew())
        editor.foreach: value =>
          tab.text.foreach(value.restoreText(_, tab.dirty))
      tabs.selectIndex(editorLayout.selectedTab)
      if primaryEditorPane.isEmpty then primaryEditorPane = Some(pane)
    pane.panelGroup.foreach(_.selectPanel(layout.selectedPanel))
    pane.restoreView(layout.selectedView)

  /** Restore the window-level panel-only presentation after pane state. */
  private[ide] def restorePanelsOnly(value: Boolean): Unit =
    if value then showPanelsOnly()

  /** The pane that split and View-menu actions operate on. */
  private[ide] def activePane: WorkspacePane =
    if activePaneRef == null then initialPanelPane else activePaneRef

  private[ide] def setActivePane(pane: WorkspacePane): Unit =
    if paneList.contains(pane) then
      if activePaneRef != null && (activePaneRef ne pane) then activePaneRef.setActive(false)
      activePaneRef = pane
      pane.setActive(true)

  private[ide] def editorViewActivated(pane: WorkspacePane): Unit =
    panelsOnly = false
    setActivePane(pane)

  private[ide] def editorGroupRemoved(pane: WorkspacePane): Unit =
    if primaryEditorPane.contains(pane) then
      primaryEditorPane = editorGroups.headOption.map(_.pane)

  /** Every editor-tab group in this window. */
  private[ide] def editorGroups: Seq[EditorTabs] =
    panes.flatMap(_.editorTabs)

  /** The editor group in the active pane, or the first available group. */
  private[ide] def activeEditorTabs: Option[EditorTabs] =
    activePane.editorTabs.orElse(editorGroups.headOption)

  private[ide] def editorTabsForActivePane: EditorTabs =
    activePane.ensureEditorTabs()

  private[ide] def nearestEditorTabs(pane: WorkspacePane): EditorTabs =
    val nearest = editorGroups.minByOption: tabs =>
      val (px, py) = paneCenter(pane)
      val (tx, ty) = paneCenter(tabs.pane)
      math.abs(px - tx) + math.abs(py - ty)
    pane.editorTabs.orElse(nearest).getOrElse(pane.ensureEditorTabs())

  /** The editor group that currently owns `editor`. */
  private[ide] def editorTabsFor(editor: FileEditor): Option[EditorTabs] =
    editorGroups.find(_.editors.contains(editor))

  /** The original panel stack, retained as a convenience for host clients. */
  def panelStack: Stack = initialPanelPane.panelStack

  /** The original panel-tab strip, retained as a convenience for host clients. */
  private[ide] def panelTabs: TabStrip = initialPanelPane.panelTabs

  /** The panel stack's empty placeholder. */
  def placeholder: Label = initialPanelPane.ensurePanelGroup().placeholder

  /** The primary editor group; empty windows create it when first requested. */
  def editorTabs: EditorTabs =
    primaryEditorPane
      .map(_.ensureEditorTabs())
      .getOrElse(activePane.ensureEditorTabs())

  /** Initial panel and editor leaves, retained for existing layout clients. */
  private[ide] def leftPane: Panel = initialPanelPane.component
  private[ide] def rightPane: Panel =
    if panelsOnly then hiddenEditorPane
    else primaryEditorPane
      .flatMap(_.editorTabs)
      .map(_.container)
      .getOrElse(activePane.component)

  def title: String = window.title
  def title_=(value: String): Unit = window.title = value

  /** The window's own name, without an open file's name in front of it. */
  private[ide] def refreshTitle(): Unit =
    window.title = activePane.editorTabs.flatMap(_.active).flatMap(_.path) match
      case Some(file) => s"${file.getFileName} — $baseTitle"
      case None       => baseTitle
    app.rebuildMoveMenus()

  /** Show the window, centred and made key/frontmost if possible. */
  def open(): Unit = window.open()

  /** Bring the window forward without necessarily making it key. */
  def show(): Unit = window.show()

  /** Hide the window without destroying it. */
  def hide(): Unit = window.hide()

  /** Whether the window is currently on screen. */
  def isVisible: Boolean = window.isVisible

  /** Close and release the window; the host routes its close event. */
  def close(): Unit = window.close()

  /** Whether the window is the active one. */
  def isActive: Boolean = window.isActive

  /** Make the window active. */
  def activate(): Unit =
    window.activate()
    app.windowActivated(this)

  /** The panels docked in this window, in placement order. */
  def panels: Seq[IdePanel] = app.panels.filter(_.window.contains(this))

  /** The root divider position, retained for older session files. */
  private[ide] def dividerPosition: Int = split.dividerPosition

  /** Number of leaf panes in the recursive layout. */
  private[ide] def paneCount: Int = paneList.length
  private[ide] def isPanelsOnly: Boolean = panelsOnly

  /** All split nodes, root first. */
  private[ide] def splitNodes: Seq[SplitPane] =
    def walk(node: LayoutNode): Seq[SplitPane] = node match
      case _: PaneNode => Seq.empty
      case branch: SplitNode => Seq(branch.split) ++ branch.children.flatMap(walk)
    walk(rootNode)

  /** Split the active leaf, preserving its surfaces in the first child. */
  private[ide] def splitActive(orientation: SplitOrientation): WorkspacePane =
    val oldPane = activePane
    val (parent, index) = parentOf(oldPane).getOrElse(
      throw new IllegalStateException("active pane is not in the window layout")
    )
    val oldBounds = oldPane.component.bounds
    val nested = SplitPane.create(parent.split, oldBounds, orientation)
    parent.split.remove(oldPane.component)
    parent.split.add(nested)

    val childBounds = Rectangle(0, 0, math.max(1, oldBounds.width), math.max(1, oldBounds.height))
    val firstComponent = createPaneComponent(nested, childBounds)
    val secondComponent = createPaneComponent(nested, childBounds)
    val dividerExtent =
      if orientation == SplitOrientation.Horizontal then oldBounds.width else oldBounds.height
    nested.dividerPosition = math.max(1, dividerExtent / 2)
    val first = wrapPane(firstComponent)
    val second = wrapPane(secondComponent)

    val panels = app.panels.filter(_.pane.contains(oldPane))
    val editors = oldPane.editorTabs.toSeq.flatMap(_.editors)
    parent.children = parent.children.updated(index, new SplitNode(
      nested,
      Vector(PaneNode(first), PaneNode(second))
    ))
    panels.foreach(app.movePanel(_, this, first))
    editors.foreach(app.moveEditor(_, this, first))
    first.retile()
    second.retile()
    if primaryEditorPane.contains(oldPane) then primaryEditorPane = Some(first)
    paneList -= oldPane
    oldPane.dispose()
    setActivePane(first)
    first

  /** Whether the active leaf belongs to a removable split. */
  private[ide] def canRemoveActiveSplit: Boolean =
    parentOf(activePane).exists(_._1.children.length > 1)

  /** Collapse the active leaf's parent split, moving its surfaces to its sibling. */
  private[ide] def removeActiveSplit(): Boolean =
    parentOf(activePane) match
      case Some((parent, index)) if parent.children.length > 1 =>
        val removed = activePane
        val siblingNode = parent.children(1 - index)
        val siblingPane = leaves(siblingNode).head
        app.panels.filter(_.pane.contains(removed)).foreach(app.movePanel(_, this, siblingPane))
        removed.editorTabs.toSeq.flatMap(_.editors).foreach(app.moveEditor(_, this, siblingPane))

        if parent eq rootNode then
          parent.split.remove(removed.component)
          parent.children = Vector(siblingNode)
        else
          val grandparent = parentOf(parent).map(_._1).getOrElse(
            throw new IllegalStateException("split node is detached from the window layout")
          )
          parent.split.remove(removed.component)
          parent.split.remove(siblingNode.component)
          grandparent.split.remove(parent.split)
          grandparent.split.add(siblingNode.component)
          val at = grandparent.children.indexWhere(_ eq parent)
          grandparent.children = grandparent.children.updated(at, siblingNode)
          parent.children = Vector.empty
          parent.split.dispose()

        paneList -= removed
        removed.dispose()
        if primaryEditorPane.contains(removed) then primaryEditorPane = Some(siblingPane)
        setActivePane(siblingPane)
        true
      case _ => false

  /** Locate the leaf under a content-area drop point. */
  private[ide] def paneAt(x: Int, y: Int): WorkspacePane =
    def contains(bounds: Rectangle, px: Int, py: Int): Boolean =
      px >= bounds.x && py >= bounds.y &&
        px <= bounds.x + bounds.width && py <= bounds.y + bounds.height

    def descend(node: LayoutNode, px: Int, py: Int): Option[WorkspacePane] = node match
      case PaneNode(pane) =>
        val bounds = pane.component.bounds
        if contains(Rectangle(0, 0, bounds.width, bounds.height), px, py) then Some(pane)
        else None
      case branch: SplitNode =>
        branch.children.iterator.flatMap: child =>
          val bounds = child.component.bounds
          if contains(bounds, px, py) then descend(child, px - bounds.x, py - bounds.y)
          else None
        .nextOption()

    // Split views use a top-origin coordinate system. Window drops arrive in
    // the content view's bottom-origin coordinates, so flip y once at the
    // root before descending through nested split frames.
    val splitY = window.bounds.height - y
    descend(rootNode, x, splitY).getOrElse(activePane)

  private[ide] def paneCenter(pane: WorkspacePane): (Int, Int) =
    def find(node: LayoutNode, originX: Int, originY: Int): Option[(Int, Int)] = node match
      case PaneNode(found) if found eq pane =>
        val bounds = found.component.bounds
        Some((originX + bounds.width / 2, originY + bounds.height / 2))
      case PaneNode(_) => None
      case branch: SplitNode =>
        branch.children.iterator.flatMap: child =>
          val bounds = child.component.bounds
          find(child, originX + bounds.x, originY + bounds.y)
        .nextOption()
    val (x, splitY) = find(rootNode, 0, 0).getOrElse(
      throw new IllegalArgumentException("pane is not in this window")
    )
    (x, window.bounds.height - splitY)

  private def leaves(node: LayoutNode): Seq[WorkspacePane] = node match
    case PaneNode(pane) => Seq(pane)
    case branch: SplitNode => branch.children.flatMap(leaves)

  private def parentOf(pane: WorkspacePane): Option[(SplitNode, Int)] =
    def find(parent: SplitNode): Option[(SplitNode, Int)] =
      parent.children.zipWithIndex.iterator.flatMap: (child, index) =>
        child match
          case PaneNode(found) if found eq pane => Some(parent -> index)
          case nested: SplitNode => find(nested)
          case _ => None
      .nextOption()
    find(rootNode)

  private def parentOf(node: SplitNode): Option[(SplitNode, Int)] =
    def find(parent: SplitNode): Option[(SplitNode, Int)] =
      parent.children.zipWithIndex.iterator.flatMap: (child, index) =>
        child match
          case found: SplitNode if found eq node => Some(parent -> index)
          case nested: SplitNode => find(nested)
          case _ => None
      .nextOption()
    find(rootNode)

  /** Present a detached panel window without creating an editor view. */
  private[ide] def showPanelsOnly(): Unit =
    panelsOnly = true
    activePane.activatePanels()
    editorGroups.foreach(_.container.setVisible(false))

  /** Reveal the active pane's editor view. */
  private[ide] def showEditors(): Unit =
    panelsOnly = false
    activePane.ensureEditorTabs().pane.activateEditors()

  /** Keep view selection sensible after a surface leaves a pane. */
  private[ide] def reconcileSurfacePresentation(): Unit =
    if paneCount == 1 && editorGroups.forall(_.count == 0) && panels.nonEmpty then showPanelsOnly()
    else if editorGroups.exists(_.count > 0) then panelsOnly = false

  private[ide] def dispose(): Unit =
    split.dispose()
    window.dispose()

  override def toString: String = s"IdeWindow($id, '${title}')"

object IdeWindow:
  /** The window's size when created. */
  private[ide] val WindowWidth = 1000
  private[ide] val WindowHeight = 700

  /** The panel-tab strip's height at the top of a view. */
  private[ide] val StripHeight = 24

  /** The tab strip's height at the top of an editor view. */
  private[ide] val TabHeight = 28

  /** The split pane's frame: it fills the window. */
  private[ide] val SplitArea = Rectangle(0, 0, WindowWidth, WindowHeight)

  /** The initial panel pane's frame. */
  private[ide] val LeftPaneArea = Rectangle(0, 0, 280, WindowHeight)

  /** The initial editor pane's frame. */
  private[ide] val RightPaneArea = Rectangle(280, 0, WindowWidth - 280, WindowHeight)

  /** The panel-tab strip's initial frame. */
  private[ide] val StripArea = Rectangle(0, WindowHeight - StripHeight, 280, StripHeight)

  /** The panel stack's initial frame. */
  private[ide] val PanelArea = Rectangle(0, 0, 280, WindowHeight - StripHeight)

  /** The choosers are buttons that never show; a token frame keeps them out
    * of the way until their panel is opened on demand. */
  private[ide] val ChooserArea = Rectangle(0, 0, 8, 8)

  /** The autocomplete popup's resting frame; it is repositioned when shown. */
  private[ide] val PopupArea = Rectangle(0, 0, 8, 8)
