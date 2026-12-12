package osui.common

/** A component that can hold child components. */
trait UiContainer extends UiComponent:
  def children: Seq[UiComponent]
  def add(child: UiComponent): Unit
  def remove(child: UiComponent): Unit
