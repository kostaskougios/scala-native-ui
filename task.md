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

Running the TextAreaExample produced this error, find the cause and fix. It crashes when I type into the text area:


💣 Program crashed: Bad pointer dereference at 0x005f35c945cfaf90

Platform: arm64 macOS 27.2.1 (26B131)

Thread 0 crashed:

  0 0x0000000189fa4820 objc_msgSend + 32 in libobjcMsgSend.dylib
  1 0x000000010c9e05f8 -[OsuiTextAreaTarget textDidChange:] + 216 in libosui_jni.dylib
  2 0x00000001866ea17c __CFNOTIFICATIONCENTER_IS_CALLING_OUT_TO_AN_OBSERVER__ + 148 in CoreFoundation
  3 0x0000000186779288 ___CFXRegistrationPost_block_invoke + 92 in CoreFoundation
  4 0x00000001867791cc _CFXRegistrationPost + 440 in CoreFoundation
  5 0x00000001866b635c _CFXNotificationPost + 688 in CoreFoundation
  6 0x0000000182b6f37c -[NSNotificationCenter postNotificationName:object:userInfo:] + 88 in Foundation
  7 0x000000018c549104 -[NSTextView(NSSharing) didChangeText] + 444 in AppKit
  8 0x000000018c546eec -[NSTextView _insertText:replacementRange:] + 2320 in AppKit
  9 0x000000018897660c -[NSTextContentManager performEditingTransactionUsingBlock:] + 44 in UIFoundation
 10 0x000000018c5465c0 -[NSTextView insertText:replacementRange:] + 144 in AppKit
 11 0x000000018ce8ffb0 __99-[NSTextInputContext(NSInputContext_WithCompletion) insertText:replacementRange:completionHandler:]_block_invoke + 68 in AppKit
 12 0x000000018c773924 +[NSInputAnalytics(TrackedActionsManager) allowActionTrackingAnalyticsWithName:forAction:] + 152 in AppKit
 13 0x000000018c54603c -[NSTextInputContext(NSInputContext_WithCompletion) insertText:replacementRange:completionHandler:] + 300 in AppKit
 14 0x000000018ce83fb8 __55-[NSTextInputContext handleTSMEvent:completionHandler:]_block_invoke_2.259 + 80 in AppKit
 15 0x000000018c545e44 -[NSTextInputContext do_HandleTSMEvent_insertFixLenTextLoop:whileCondition:dispatchWorkEach:afterEachInsertText:continuation:] + 288 in AppKit
 16 0x000000018c545ad8 -[NSTextInputContext tryHandleTSMEvent_insertFixLenText_withContext:dispatchCondition:setupForDispatch:nestedWorkaroundCondition:nestedWorkaroundDispatchWork:loopCondition:dispatchWorkEach:afterEachInsertText:continuation:] + 584 in AppKit
 17 0x000000018ce83440 __55-[NSTextInputContext handleTSMEvent:completionHandler:]_block_invoke.235 + 2664 in AppKit
 18 0x000000018c54541c -[NSTextInputContext(NSInputContext_WithCompletion) hasMarkedTextWithCompletionHandler:] + 148 in AppKit
 19 0x000000018c54530c __55-[NSTextInputContext handleTSMEvent:completionHandler:]_block_invoke_2 + 184 in AppKit
 20 0x000000018c5451c4 -[NSTextInputContext tryHandleTSMEvent_HasMarkedText_withDispatchCondition:dispatchWork:continuation:] + 196 in AppKit
 21 0x000000018c5442f8 -[NSTextInputContext handleTSMEvent:completionHandler:] + 2608 in AppKit
 22 0x000000018c54383c _NSTSMEventHandler + 248 in AppKit
 23 0x0000000190ea0290 DispatchEventToHandlers(EventTargetRec*, OpaqueEventRef*, HandlerCallRec*) + 1248 in HIToolbox
 24 0x000000019102cf6c SendEventToEventTargetInternal(OpaqueEventRef*, OpaqueEventTargetRef*, HandlerCallRec*) + 316 in HIToolbox
 25 0x000000019102d0e8 SendEventToEventTargetWithOptions + 44 in HIToolbox
 26 0x0000000190f1a7a4 SendTSMEvent_WithCompletionHandler + 432 in HIToolbox
 27 0x0000000190f1ac24 __SendUnicodeTextAEToUnicodeDoc_WithCompletionHandler_block_invoke + 288 in HIToolbox
 28 0x0000000190f1b144 __SendFilterTextEvent_WithCompletionHandler_block_invoke + 236 in HIToolbox
 29 0x0000000190f1a7fc SendTSMEvent_WithCompletionHandler + 520 in HIToolbox
 30 0x0000000190f1aabc SendFilterTextEvent_WithCompletionHandler + 260 in HIToolbox
 31 0x0000000190f17be0 SendUnicodeTextAEToUnicodeDoc_WithCompletionHandler + 312 in HIToolbox
 32 0x0000000190f1ba10 __utDeliverTSMEvent_WithCompletionHandler_block_invoke_2 + 220 in HIToolbox
 33 0x0000000190f1b824 __utDeliverTSMEvent_WithCompletionHandler_block_invoke + 284 in HIToolbox
 34 0x0000000190f173e8 TSMKeyEvent_WithCompletionHandler + 616 in HIToolbox
 35 0x0000000190f21c90 __TSMProcessRawKeyEventWithOptionsAndCompletionHandler_block_invoke_5 + 316 in HIToolbox
 36 0x0000000190f21b3c __TSMProcessRawKeyEventWithOptionsAndCompletionHandler_block_invoke_4 + 412 in HIToolbox
 37 0x0000000190f218f0 __TSMProcessRawKeyEventWithOptionsAndCompletionHandler_block_invoke_3 + 356 in HIToolbox
 38 0x0000000190f21644 __TSMProcessRawKeyEventWithOptionsAndCompletionHandler_block_invoke_2 + 320 in HIToolbox
 39 0x0000000190f213c4 __TSMProcessRawKeyEventWithOptionsAndCompletionHandler_block_invoke + 320 in HIToolbox
 40 0x0000000190f20f14 TSMProcessRawKeyEventWithOptionsAndCompletionHandler + 2708 in HIToolbox
 41 0x000000018ce8b0fc __84-[NSTextInputContext _handleEvent:options:allowingSyntheticEvent:completionHandler:]_block_invoke_2.801 + 184 in AppKit
 42 0x000000018ce8abfc __204-[NSTextInputContext tryTSMProcessRawKeyEvent_orSubstitution:dispatchCondition:setupForDispatch:furtherCondition:doubleSpaceSubstitutionCondition:doubleSpaceSubstitutionWork:dispatchTSMWork:continuation:]_block_invoke.781 + 208 in AppKit
 43 0x000000018c5436ac -[NSTextInputContext tryDoubleSpaceSubstitution_WithDispatchCondition:dispatchSubstitutionWork:continuation:] + 232 in AppKit
 44 0x000000018c542440 -[NSTextInputContext tryTSMProcessRawKeyEvent_orSubstitution:dispatchCondition:setupForDispatch:furtherCondition:doubleSpaceSubstitutionCondition:doubleSpaceSubstitutionWork:dispatchTSMWork:continuation:] + 464 in AppKit
 45 0x000000018c5419b4 -[NSTextInputContext _handleEvent:options:allowingSyntheticEvent:completionHandler:] + 1820 in AppKit
 46 0x000000018c541258 -[NSTextInputContext _handleEvent:allowingSyntheticEvent:] + 132 in AppKit
... 
 64 0x0000000100a51a9c JavaMain + 1916 in libjli.dylib
 65 0x0000000100a544f0 __JVMInit_block_invoke + 72 in libjli.dylib
 66 0x0000000182ba4334 __NSBLOCKOPERATION_IS_CALLING_OUT_TO_A_BLOCK__ + 24 in Foundation
 67 0x0000000182ba4204 -[NSBlockOperation main] + 88 in Foundation
 68 0x0000000182ba41a4 __NSOPERATION_IS_INVOKING_MAIN__ + 16 in Foundation
 69 0x0000000182ba35b4 -[NSOperation start] + 640 in Foundation
 70 0x0000000182bdeea0 __NSThreadPerformPerform + 264 in Foundation
 71 0x00000001866f5920 __CFRUNLOOP_IS_CALLING_OUT_TO_A_SOURCE0_PERFORM_FUNCTION__ + 28 in CoreFoundation
 72 0x00000001866f58b4 __CFRunLoopDoSource0 + 224 in CoreFoundation
 73 0x00000001866f55ec __CFRunLoopDoSources0 + 232 in CoreFoundation
 74 0x00000001866f41bc __CFRunLoopRun + 832 in CoreFoundation
 75 0x00000001867cec10 _CFRunLoopRunSpecificWithOptions + 536 in CoreFoundation
 76 0x0000000100a53b7c CreateExecutionEnvironment + 408 in libjli.dylib
 77 0x0000000100a4fdb8 JLI_Launch + 584 in libjli.dylib
 78 0x0000000100a1d01c main + 388 in java

Backtrace took 0.20s

Code standards, apply these and fix existing code if necessary:
- Use identation based syntax. Fix any code that still uses brackets but only if you bump into it.
- Don't use
  catch { case _: Throwable => ... }
  This now gives a warning in scala.
  Instead use
    import scala.util.control.NonFatal
    catch
      case t if NonFatal(t) =>
