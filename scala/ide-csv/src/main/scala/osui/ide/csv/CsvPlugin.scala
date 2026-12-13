package osui.ide.csv

import osui.ide.EditorConfig
import osui.ide.IdeHost
import osui.ide.IdePlugin

/**
 * The CSV plugin: the `.csv` extension registered with the editor framework,
 * its highlighting rules the [[CsvHighlighter]]. The editor framework looks
 * the configuration up by the open file's extension, so a `.csv` file opened
 * in any window is highlighted as one — and re-highlighted on every edit.
 */
final class CsvPlugin extends IdePlugin:

  override def id: String = CsvPlugin.PluginId
  override def name: String = CsvPlugin.PluginName

  override def onLoad(host: IdeHost): Unit =
    host.registerFileEditor(CsvPlugin.Extension, CsvPlugin.config)

  override def onUnload(): Unit = ()

object CsvPlugin:
  /** The plugin's id, as the service file names it. */
  val PluginId: String = "aide.csv"

  /** The plugin's display name. */
  val PluginName: String = "CSV"

  /** The extension the plugin registers, leading dot and all. */
  val Extension: String = ".csv"

  /** The editor configuration the plugin registers for the extension. */
  val config: EditorConfig =
    EditorConfig("CSV", highlighter = Some(CsvHighlighter), icon = "tablecells")