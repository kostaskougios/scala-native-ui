package osui.ide.problems

import osui.common.ItemActivatedEvent
import osui.common.TreeNode
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.Subscription
import osui.ide.IdeHost
import osui.ide.IdePanel
import osui.ide.IdePlugin
import osui.ide.IdeProblem
import osui.ide.IdeViewProvider
import osui.ide.PanelPlacement
import osui.ide.ProblemSeverity
import osui.ide.IdeWindow
import osui.ui.Tree

import scala.collection.mutable

/** Dockable, multi-instance view of diagnostics reported by all plugins. */
final class ProblemsPlugin extends IdePlugin:
  override def id: String = ProblemsPlugin.PluginId
  override def name: String = "Problems"

  private var host: Option[IdeHost] = None
  private var subscription: Option[Subscription] = None
  private val instances = mutable.ArrayBuffer.empty[Instance]
  private val instanceLock = new Object
  private var instanceCounter = 0L

  private final class Instance(val panelId: String):
    @volatile var tree: Option[Tree] = None
    @volatile var problems: Seq[IdeProblem] = Seq.empty
    lazy val panel: IdePanel =
      val created = new IdePanel(panelId, ProblemsPlugin.PanelTitle, stack => createContent(this, stack))
      created.initialPlacement = PanelPlacement.Bottom
      created.setCloseHook(() => tree = None)
      created

  override def onLoad(host: IdeHost): Unit =
    this.host = Some(host)
    val initial = createInstance(ProblemsPlugin.PanelId)
    host.registerPanel(initial.panel)
    host.registerView(new IdeViewProvider:
      override def id: String = ProblemsPlugin.ViewId
      override def title: String = ProblemsPlugin.PanelTitle
      override def open(host: IdeHost, window: IdeWindow): Unit =
        val instance = createInstance(nextInstanceId())
        host.registerPanel(instance.panel)
        host.showPanel(instance.panel, window)
      override def restorePanel(host: IdeHost, panelId: String): Option[IdePanel] =
        restoreInstance(panelId)
    )
    subscription = Some(host.onProblemsChanged(renderAll))

  override def onUnload(): Unit =
    for h <- host; s <- subscription do h.offProblemsChanged(s)
    subscription = None
    instanceLock.synchronized:
      instances.foreach(_.tree = None)
      instances.clear()
    host = None

  private def createInstance(id: String): Instance =
    val instance = new Instance(id)
    instanceLock.synchronized(instances += instance)
    instance

  private def nextInstanceId(): String =
    instanceCounter += 1
    s"${ProblemsPlugin.PanelId}-$instanceCounter"

  private def restoreInstance(id: String): Option[IdePanel] =
    val prefix = s"${ProblemsPlugin.PanelId}-"
    id.stripPrefix(prefix).toLongOption.filter(_ > 0).filter(_ => id.startsWith(prefix)).map: n =>
      instanceCounter = math.max(instanceCounter, n)
      createInstance(id).panel

  private def createContent(instance: Instance, parent: UiContainer): UiComponent =
    val tree = Tree.create(Nil, parent, IdeWindow.PanelArea)
    tree.onItemActivated(event => activate(instance, event))
    instance.tree = Some(tree)
    render(instance, host.fold(Seq.empty[IdeProblem])(_.problems))
    tree

  private def renderAll(problems: Seq[IdeProblem]): Unit =
    instanceLock.synchronized(instances.toSeq).foreach(render(_, problems))

  private def render(instance: Instance, problems: Seq[IdeProblem]): Unit =
    instance.problems = problems
    instance.tree.foreach(_.setNodes(problems.map(problem => TreeNode(format(problem), -1))))

  private def activate(instance: Instance, event: ItemActivatedEvent): Unit =
    instance.problems.lift(event.index).foreach(problem => host.foreach(_.activateProblem(problem)))

  private def format(problem: IdeProblem): String =
    val position = problem.path.map(_.getFileName.toString).toSeq ++
      problem.line.map(line =>
        s"$line${problem.column.map(c => s":$c").getOrElse("")}"
      ).toSeq
    val location = if position.nonEmpty then s"${position.mkString(":")}: " else ""
    val severity = problem.severity match
      case ProblemSeverity.Error => "Error"
      case ProblemSeverity.Warning => "Warning"
      case ProblemSeverity.Information => "Info"
    s"$severity  ${problem.source}  $location${problem.message}"

object ProblemsPlugin:
  val PluginId = "aide.problems"
  val PanelId = "aide.problems.panel"
  val ViewId = "aide.problems.view"
  val PanelTitle = "Problems"
