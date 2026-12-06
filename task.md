This project is about creating scala libraries that can communicate with the native UI
api of this operating system. Create or resume work on it.

These scala libraries should work across these operating systems: MacOS, Windows, Linux.
Scala and native code should exist for most of the available UI elements that are common across these operating systems. 
Scala will call native code via JNI. The scala API should have methods that create the controls but also event processing
methods so that i.e. if a button is clicked the scala code can handle the event.

These modules should exist:

- macos : macos native code that creates UI elements according to scala calls.
- [windows and linux, not yet required, skip these]
- scala : a scala project with a build.sbt. It should contain the following modules:
  - common : traits for the various OS UI components. These traits will be extended by the OS specific modules
  - macos : os-specifyc module for macos that implements the traits and calls the native code.
  - [windows and linux, not yet required, skip these]
  - examples : a project with examples for each UI component, each example will probably need to create a window, render the component
      and showcase event handling for this component.

The file plan.md should contain a list of all UI elements that must be implemented along with other necessary elements like
windoe creation. Create it if necessary. This list should be complete and contain all UI elements that are common in the 3 OS's. 

Your task is to implement 1 UI element from the list. Implementation should include:
- the native implementation
- scala/common traits
- scala/OS-specific implementation where the common traits will be implemented and JNI calls will be done to the native code.
- tests for these using scalatest 
- at least 1 example into scala/examples. More if the UI component is complicated.

Also maintain the .gitignore file as required.

Command line tools available include sbt, scala, swing. DO NOT INSTALL ANYTHING. Ask for a tool if it is missing and terminate.
Do not navigate to any directory above the current directory. Again ask if you need to do that and terminate.

As soon as you complete 1 UI element, put a check near it in plan.md so that next time you pick the next control. And then terminate.

The following task progressed a lot but some things may be missing but also make sure all tests pass correctly:
It seems the macos scala UI classes have a Mac prefix. We don't want that. We want the scala code using the UI classes to use the same
class name across operating systems. We will then compile UI code using the macos module if we are on mac, or against the win or linux
module if we are on win or linux. But our scala UI code should be the same across operating systems. Fix that first.

Also do the window-related tasks first.

Code standards, apply these and fix existing code if necessary:
- Use identation based syntax. Fix any code that still uses brackets but only if you bump into it.
- Don't use
  catch { case _: Throwable => ... }
  This now gives a warning in scala.
  Instead use
    import scala.util.control.NonFatal
    catch
      case t if NonFatal(t) =>
