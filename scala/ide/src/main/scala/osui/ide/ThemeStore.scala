package osui.ide

import java.nio.file.Path

/**
 * The source of user-defined themes: the YAML files under
 * `~/.aide/themes/<id>.yaml`.
 *
 * The core knows the built-in themes ([[Theme.builtIns]]) and nothing else; a
 * plugin supplies the user themes by registering a store with the host
 * ([[IdeHost.registerThemeStore]]) — the `ide-settings` plugin does, from the
 * files it discovers. The host lists [[Theme.builtIns]] first and lets a
 * store's themes replace a built-in of the same id, so a user file can
 * customise `dark` without losing the rest.
 *
 * A store never throws: a missing directory, an unreadable or malformed file is
 * skipped, and the IDE falls back to the built-ins rather than failing to boot.
 */
trait ThemeStore:
  /** The themes the store discovered, in a stable order. Never throws. */
  def themes: Seq[Theme]

  /**
   * Create a theme named `displayName`, seeded from `template`, and return its
   * file path. A store that does not support creation returns `None`; failures
   * are reported the same way rather than thrown.
   */
  def createTheme(displayName: String, template: Theme): Option[Path] = None