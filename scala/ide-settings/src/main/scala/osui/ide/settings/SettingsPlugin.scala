package osui.ide.settings

import osui.ide.IdeHost
import osui.ide.IdePlugin

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import scala.util.control.NonFatal

/**
 * The settings plugin: the YAML engine behind the IDE's configuration.
 *
 * On load it points the host's settings service at [[YamlSettings]] — the
 * `~/.aide/settings.yaml` store, replaced for the in-memory default — loads
 * `~/.aide/keys.yaml` into the command registry, registers the [[YamlThemeStore]]
 * of the `~/.aide/themes` files, and watches the settings and keys files so an
 * edit applies without a restart. On unload the watches stop.
 *
 * The directory is `~/.aide` unless the `aide.settings.dir` system property
 * says otherwise (what the tests use to keep their hands off the real home);
 * the poll interval is a second unless `aide.settings.poll` shortens it.
 * Neither file existing is the normal first-run state: the stores fall back
 * to their defaults and report nothing.
 */
final class SettingsPlugin extends IdePlugin:

  override def id: String = "aide.settings"
  override def name: String = "Settings"

  private var settingsStore: Option[YamlSettings] = None
  private var keysStore: Option[KeysStore] = None

  override def onLoad(host: IdeHost): Unit =
    val dir = SettingsPlugin.dir
    // A directory that cannot be created is not fatal: the stores read a
    // missing file as their defaults, so the IDE still boots.
    try Files.createDirectories(dir)
    catch case t if NonFatal(t) => ()

    val settings = new YamlSettings(dir.resolve("settings.yaml"), SettingsPlugin.pollMs)
    settings.load()
    settings.error.foreach(msg => host.reportError(s"settings.yaml: $msg — using defaults"))
    host.registerSettings(settings)
    settings.start()
    settingsStore = Some(settings)

    // The theme files live beside the settings, under a `themes` subdirectory;
    // the `theme` settings key (read from the store above) names the active one.
    host.registerThemeStore(new YamlThemeStore(dir.resolve("themes")))

    val keys = new KeysStore(dir.resolve("keys.yaml"), host.commands, SettingsPlugin.pollMs)
    keys.load()
    keys.error.foreach(msg => host.reportError(s"keys.yaml: $msg — using defaults"))
    keys.start()
    keysStore = Some(keys)

    host.reportInfo(s"settings: $dir")

  override def onUnload(): Unit =
    settingsStore.foreach(_.stop())
    keysStore.foreach(_.stop())
    settingsStore = None
    keysStore = None

object SettingsPlugin:

  /** The configuration directory: the system property, else `~/.aide`. */
  def dir: Path =
    sys.props
      .get("aide.settings.dir")
      .map(Paths.get(_))
      .getOrElse(Paths.get(sys.props("user.home"), ".aide"))

  /** How often the watched files are polled; a second by default. */
  def pollMs: Int =
    sys.props.get("aide.settings.poll").flatMap(_.toIntOption).filter(_ >= 50).getOrElse(1000)