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

The file ui-lib-plan.md should contain a list of all UI elements that must be implemented along with other necessary elements like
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

As soon as you complete 1 task from ui-lib-plan.md, put a check near it so that next time you pick the next. Then git commit
with your name followed by ":" and then a very brief 1-2 lines describing the change brielfly pointing to the test case class
name and example class name. And then pick the next task.
- Move each completed checklist task from ui-lib-plan.md to ui-lib-plan-done.md, keeping only unfinished work in the active plan.
Don't ask which task and you don't have to pick them in order if it is better to pick something out of order. Don't ask what
the user thinks is best approach, just use what you would recommend.

Code standards, apply these and fix existing code if necessary:
- Use identation based syntax. Fix any code that still uses brackets but only if you bump into it.
- Don't use
  catch { case _: Throwable => ... }
  This now gives a warning in scala.
  Instead use
    import scala.util.control.NonFatal
    catch
      case t if NonFatal(t) =>
- Tests should be agent-friendly, i.e. they should have a reasonable timeout so that they don't get stuck while an agent runs them