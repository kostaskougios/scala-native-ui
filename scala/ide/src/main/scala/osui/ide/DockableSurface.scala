package osui.ide

import scala.collection.mutable

/**
 * A surface that an IDE window can host. Panels and editor documents share
 * this contract so window layout code never depends on a surface's concrete
 * implementation.
 */
trait DockableSurface:
  def surfaceId: String
  def surfaceTitle: String
  def surfaceKind: DockableSurfaceKind

enum DockableSurfaceKind:
  case Panel
  case Editor
  case EditorGroup

/**
 * Registry of transferable surfaces. It keeps stable identities available to
 * drag payloads and window-drop routing.
 */
final class DockableSurfaceRegistry:
  private val surfaces = mutable.LinkedHashMap.empty[String, DockableSurface]

  def register(surface: DockableSurface): Unit =
    synchronized:
      if surface != null && surface.surfaceId.nonEmpty then
        surfaces.update(surface.surfaceId, surface)

  def unregister(id: String): Unit =
    synchronized:
      if id != null then surfaces.remove(id)

  def find(id: String): Option[DockableSurface] =
    synchronized:
      if id == null then None else surfaces.get(id)

  def all: Seq[DockableSurface] = synchronized(surfaces.values.toSeq)
