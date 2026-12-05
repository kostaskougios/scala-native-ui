package osui.ui

import osui.common._
import osui.macos.{JniBridge, WindowCloseCallback}

import java.util.concurrent.{ConcurrentHashMap, CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong}

/**
 * Top-level window — `NSWindow` on macOS, a registered window class on
 * Windows, a `GtkWindow` on Linux.
 *
 * Lives in the OS-neutral `osui.ui` package so application code does not have
 * to know which platform it is compiled against.
 */
final class Window private (
     private[osui] val nativeHandle: Long,
     private[osui] val bridge: JniBridge
 ) extends UiWindow {

   private val kids = scala.collection.mutable.ArrayBuffer.empty[UiComponent]

   /** Close listeners keyed by subscription handle. */
   private val closeListeners = new ConcurrentHashMap[Long, () => Unit]()
   private val closeFired = new AtomicBoolean(false)
   private val closedSignal = new CountDownLatch(1)
   private val subCounter = new AtomicLong(0L)

   override def id: Long = nativeHandle
   override def children: Seq[UiComponent] = kids.synchronized(kids.toSeq)

   override def title: String = bridge.nWindowTitle(nativeHandle)
   override def title_=(s: String): Unit = bridge.nWindowSetTitle(nativeHandle, s)

   override def add(child: UiComponent): Unit = kids.synchronized { kids += child }
   override def remove(child: UiComponent): Unit = kids.synchronized {
     val idx = kids.indexOf(child)
     if (idx >= 0) kids.remove(idx)
   }

   override def text: String = title
   override def text_=(s: String): Unit = title = s
   override def isEnabled: Boolean = true
   override def setEnabled(enabled: Boolean): Unit = {}
   override def isVisible: Boolean = true
   override def setVisible(visible: Boolean): Unit = {}
   override def bounds: Rectangle = Rectangle(0, 0, 0, 0)
   override def setBounds(r: Rectangle): Unit = {}

   /** Show the window, centred and made key/frontmost. */
   override def open(): Unit = {
     bridge.nWindowOpen(nativeHandle)
     installCloseListenerIfNeeded()
   }

   /** Order the window front without making it key. */
   def show(): Unit = bridge.nWindowShow(nativeHandle)

   /** Close the window, notifying any registered close listeners. */
   override def close(): Unit = {
     bridge.nWindowClose(nativeHandle)
     notifyClosed()
   }

   override def onClose(listener: () => Unit): Subscription = {
     val sub = Subscription(subCounter.incrementAndGet())
     closeListeners.put(sub.handle, listener)
     installCloseListenerIfNeeded()
     sub
   }

   /** Await the window being closed, up to `timeoutMs`. Used by examples. */
   def awaitClose(timeoutMs: Long = 3600000L): Boolean =
     closedSignal.await(timeoutMs, TimeUnit.MILLISECONDS)

   /** True once the window has been closed. */
   def isClosed: Boolean = closeFired.get()

   private val closeListenerInstalled = new AtomicBoolean(false)

   private def installCloseListenerIfNeeded(): Unit = {
     if (closeListenerInstalled.get()) return
     closeListenerInstalled.set(true)
     bridge.nWindowSetCloseCallback(
       nativeHandle,
       new WindowCloseCallback {
         override def onClose(): Unit = notifyClosed()
       }
     )
   }

   private def notifyClosed(): Unit = {
     if (closeFired.compareAndSet(false, true)) {
       closeListeners.forEach((_, l) => l())
       closedSignal.countDown()
     }
   }
 }

object Window {
   def create(title: String, width: Int, height: Int): Window = {
     val bridge = Ui.nativeBridge
     val handle = bridge.nWindowCreate(title, 0, 0, width, height)
     new Window(handle, bridge)
   }
 }