package osui.ide

import osui.common.VerticalAlignment
import osui.ui.Autoresize
import osui.ui.Label
import osui.ui.Panel
import osui.ui.Stack
import osui.ui.TabStrip

import scala.collection.mutable

/** One leaf in a window's recursive split layout. */
private[ide] final class WorkspacePane(
    val window: IdeWindow,
    val component: Panel
):
  private val viewStack =
    val stack = Stack.create(component, component.bounds)
    Autoresize.set(stack, Autoresize.WidthSizable | Autoresize.HeightSizable)
    stack

  private val viewTabs =
    val bounds = component.bounds
    val tabs =
      TabStrip.create(Nil, component, WorkspacePane.tabsArea(bounds.width, bounds.height))
    tabs.verticalAlignment = VerticalAlignment.Center
    Autoresize.set(tabs, Autoresize.MinYMargin | Autoresize.WidthSizable)
    tabs.onDragEndedOutside(payload => window.app.tearOffSurface(payload))
    tabs.setClosable(true)
    tabs.onCloseRequested(() => closeViewAt(tabs.selectedIndex))
    tabs.onSelectionChanged: event =>
      viewStack.selectedIndex = event.selectedIndex
      window.setActivePane(this)
    tabs.setVisible(false)
    tabs

  private val emptyLabel = Label.create("Empty pane", viewStack, viewStack.bounds)
  viewStack.add(emptyLabel)
  viewStack.selectedIndex = 0

  private final case class View(title: String, component: Panel)
  private val views = mutable.ArrayBuffer.empty[View]
  private var panelGroupRef: Option[PanelGroup] = None
  private var editorTabsRef: Option[EditorTabs] = None

  def panelGroup: Option[PanelGroup] = panelGroupRef
  def editorTabs: Option[EditorTabs] = editorTabsRef
  private[ide] def viewTabStrip: TabStrip = viewTabs
  def hasPanelGroup: Boolean = panelGroupRef.nonEmpty
  def selectedView: Option[String] = views.lift(viewStack.selectedIndex).map(_.title)
  def panelStack: Stack = ensurePanelGroup().stack
  def panelTabs: TabStrip = ensurePanelGroup().panelTabs

  def ensurePanelGroup(): PanelGroup =
    panelGroupRef.getOrElse:
      val group = new PanelGroup(Panel.create(viewStack, viewStack.bounds))
      panelGroupRef = Some(group)
      val (background, _) = window.app.surfacePalette(window)
      group.component.backgroundColor_=(background)
      addView("Panels", group.component)
      group

  def ensureEditorTabs(): EditorTabs =
    editorTabsRef.getOrElse:
      val host = Panel.create(viewStack, viewStack.bounds)
      val tabs = new EditorTabs(window, this, host)
      editorTabsRef = Some(tabs)
      window.app.surfaceRegistry.register(tabs)
      addView("Editor", host)
      tabs

  def activatePanels(): Unit =
    panelGroupRef.foreach(group => selectView(group.component))
    window.setActivePane(this)

  def activateEditors(): Unit =
    editorTabsRef.foreach: tabs =>
      tabs.container.setVisible(true)
      selectView(tabs.container)
    window.editorViewActivated(this)

  def restoreView(title: Option[String]): Unit =
    title match
      case Some("Panels") => panelGroupRef.foreach(group => selectView(group.component))
      case Some("Editor") => editorTabsRef.foreach(tabs => selectView(tabs.container))
      case _              => ()

  def retile(): Unit =
    val bounds = component.bounds
    viewStack.setBounds(contentArea)
    viewTabs.setBounds(WorkspacePane.tabsArea(bounds.width, bounds.height))
    views.foreach: view =>
      view.component.setBounds(contentArea)
    panelGroupRef.foreach(_.retile())
    editorTabsRef.foreach(_.retile())

  def panels: Seq[IdePanel] =
    panelGroupRef.toSeq.flatMap(_.panels)

  def dispose(): Unit =
    editorTabsRef.foreach(tabs => window.app.surfaceRegistry.unregister(tabs.surfaceId))
    component.dispose()

  private[ide] def setActive(active: Boolean): Unit =
    val (surfaceBackground, _) = window.app.surfacePalette(window)
    component.backgroundColor_=(surfaceBackground)
    panelGroupRef.foreach(_.component.backgroundColor_=(surfaceBackground))
    val (background, foreground) = window.app.paneHeaderPalette(window, active)
    viewTabs.setPalette(background, foreground)
    panelGroupRef.foreach(_.panelTabs.setPalette(background, foreground))

  private def closeViewAt(index: Int): Unit =
    views.lift(index).foreach:
      case View("Panels", _) =>
        if panels.isEmpty then removePanelGroupIfEmpty()
        else window.app.closePanePanels(this)
      case View("Editor", _) => editorTabsRef.foreach(window.app.closeEditorGroup)
      case _                 => ()

  private[ide] def removePanelGroupIfEmpty(): Unit =
    panelGroupRef.filter(_.panels.isEmpty).foreach: group =>
      val removedIndex = views.indexWhere(_.component eq group.component)
      val previousSelection = viewStack.selectedIndex
      viewStack.remove(group.component)
      if removedIndex >= 0 then views.remove(removedIndex)
      panelGroupRef = None
      group.component.dispose()
      updateViewsAfterRemoval(removedIndex, previousSelection)
      retile()

  private[ide] def removeEditorTabs(tabs: EditorTabs): Unit =
    if editorTabsRef.contains(tabs) && tabs.count == 0 then
      val removedIndex = views.indexWhere(_.component eq tabs.container)
      val previousSelection = viewStack.selectedIndex
      viewStack.remove(tabs.container)
      if removedIndex >= 0 then views.remove(removedIndex)
      editorTabsRef = None
      window.app.surfaceRegistry.unregister(tabs.surfaceId)
      tabs.disposeEmpty()
      updateViewsAfterRemoval(removedIndex, previousSelection)
      retile()
      window.editorGroupRemoved(this)

  private def updateViewsAfterRemoval(removedIndex: Int, previousSelection: Int): Unit =
    if views.isEmpty then
      viewStack.add(emptyLabel)
      viewStack.selectedIndex = 0
      viewTabs.setTabs(Nil)
      viewTabs.setDragPayloads(Nil)
      viewTabs.setVisible(true)
    else
      val selected =
        if previousSelection == removedIndex then math.min(removedIndex, views.length - 1)
        else if previousSelection > removedIndex then previousSelection - 1
        else previousSelection
      viewTabs.setTabs(views.map(_.title).toSeq)
      viewTabs.setDragPayloads(viewPayloads)
      viewStack.selectedIndex = selected
      viewTabs.selectedIndex = selected

  private def addView(title: String, view: Panel): Unit =
    if viewStack.children.contains(emptyLabel) then viewStack.remove(emptyLabel)
    viewStack.add(view)
    views += View(title, view)
    if views.nonEmpty then
      val area = contentArea
      viewStack.setBounds(area)
      viewTabs.setVisible(true)
      views.foreach(_.component.setBounds(area))
    val selected = views.length - 1
    viewTabs.setTabs(views.map(_.title).toSeq)
    viewTabs.setDragPayloads(viewPayloads)
    viewStack.selectedIndex = selected
    viewTabs.selectedIndex = selected
    retile()
    window.setActivePane(this)

  private def viewPayloads: Seq[String] =
    views.iterator.map: view =>
      editorTabsRef
        .filter(_.container eq view.component)
        .map(_.surfaceId)
        .getOrElse("")
    .toSeq

  private def selectView(view: Panel): Unit =
    val index = views.indexWhere(_.component eq view)
    if index >= 0 then
      viewStack.selectedIndex = index
      viewTabs.selectedIndex = index

  private def contentArea =
    val bounds = component.bounds
    WorkspacePane.contentArea(bounds.width, bounds.height)

  final class PanelGroup private[WorkspacePane] (val component: Panel):
    val stack =
      val bounds = component.bounds
      val s = Stack.create(component, WorkspacePane.groupContentArea(bounds.width, bounds.height))
      Autoresize.set(s, Autoresize.WidthSizable | Autoresize.HeightSizable)
      s

    val placeholder: Label =
      val label = Label.create("No panel", stack, WorkspacePane.ContentArea)
      stack.add(label)
      stack.selectedIndex = 0
      label

    val panelTabs =
      val bounds = component.bounds
      val tabs = TabStrip.create(
        Nil,
        component,
        WorkspacePane.groupTabsArea(bounds.width, bounds.height)
      )
      tabs.verticalAlignment = VerticalAlignment.Center
      Autoresize.set(tabs, Autoresize.MinYMargin | Autoresize.WidthSizable)
      tabs.onDragEndedOutside(payload => window.app.tearOffSurface(payload))
      tabs.setClosable(true)
      tabs.onCloseRequested(() => window.app.closePanelAt(WorkspacePane.this, tabs.selectedIndex))
      tabs.onSelectionChanged(event =>
        window.app.selectPanel(window, WorkspacePane.this, event.selectedIndex)
      )
      tabs

    def panels: Seq[IdePanel] =
      val content = stack.children.toSet
      val located = window.app.panels.filter: panel =>
        panel.pane.contains(WorkspacePane.this) && panel.content.exists(content)
      located.sortBy(panel => stack.children.indexWhere(panel.content.contains))

    def selectedPanelIndex: Int =
      val index = stack.selectedIndex - 1
      if index >= 0 && index < panels.length then index else -1

    def selectPanel(index: Int): Unit =
      if index >= 0 && index < panels.length then
        val childIndex = stack.children.indexWhere(panels(index).content.contains)
        if childIndex >= 0 then stack.selectedIndex = childIndex

    def retile(): Unit =
      val bounds = component.bounds
      stack.setBounds(WorkspacePane.groupContentArea(bounds.width, bounds.height))
      panelTabs.setBounds(WorkspacePane.groupTabsArea(bounds.width, bounds.height))

object WorkspacePane:
  private[ide] val FullArea =
    osui.common.Rectangle(0, 0, IdeWindow.WindowWidth, IdeWindow.WindowHeight)
  private[ide] val ContentArea =
    osui.common.Rectangle(0, 0, IdeWindow.WindowWidth, IdeWindow.WindowHeight - IdeWindow.StripHeight)
  private[ide] val TabsArea =
    osui.common.Rectangle(
      0,
      IdeWindow.WindowHeight - IdeWindow.StripHeight,
      IdeWindow.WindowWidth,
      IdeWindow.StripHeight
    )

  private[ide] def groupContentArea(width: Int, height: Int) =
    osui.common.Rectangle(0, 0, width, math.max(0, height - IdeWindow.StripHeight))

  private[ide] def groupTabsArea(width: Int, height: Int) =
    osui.common.Rectangle(
      0,
      math.max(0, height - IdeWindow.StripHeight),
      width,
      IdeWindow.StripHeight
    )

  private[ide] def contentArea(width: Int, height: Int) =
    osui.common.Rectangle(0, 0, width, math.max(0, height - IdeWindow.StripHeight))

  private[ide] def tabsArea(width: Int, height: Int) =
    osui.common.Rectangle(
      0,
      math.max(0, height - IdeWindow.StripHeight),
      width,
      IdeWindow.StripHeight
    )
