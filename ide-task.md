Create an IDE app as a native UI app in Scala 3.

- check build.sbt and add the ide module if it doesn't exist
- it should use the scala native UI binding modules in build.sbt for the UI. If something is missing, you need to add it in ui-lib-plan.md and implement it.
- When a UI capability is missing, extend the common Scala API and native bridge together, with tests; do not implement IDE-only behavior solely in native code.
- The IDE code should allow plugins and it only should provide basic functionality. Everything else (including file management, settings etc) should be a plugin on a separate sbt module.
- Create the ide-plan.md where you will store the plan for creating the IDE and it's plugins. Each functionality should include a checkbox so that you can check it when completed.
- Move every completed task in ide-plan.md to ide-plan-done.md, leaving only unfinished work in the active plan.

We are going to start with the basic IDE functionality:
- IDE is called AIDE
- Window(s). The IDE will have 1 window initially but it should be able to open multiple windows and move panels (i.e. the file manager panel or the errors panel) to different windows.
- Resizing a window should preserve the last dock-divider position, expand the editor pane, and resize its editor and docked-panel contents to their panes.
- Settings: The ide will store settings in ~/.aide/settings.yaml in a yaml file, the user will be able to edit it and it will be auto-reloaded. Key bindings will be in keys.yaml and should be configurable.
- The editor should be a powerful text editor that will support autocomplete, syntax highlighting and pluggable actions. Plugins will register file extensions and will register their action extensions in this editor.
- Menu's. Plugins should be able to add their own menu's (but will do in special occasions) or even just submenus to existing IDE menus.

The IDE should have
- File menu with the usual expected submenus
- Edit menu with Cut/Copy/Paste
- Project management. A project is just a directory that the user can choose.

The plugins that you will create for now should be:
- A tree file view for the open project
- a csv editor plugin that supports syntax highlighting
- an xml editor plugin that supports syntax highlighting and autocomplete (detect elements & attributes from the xml file). It should add an "Format" submenu on the "Edit" IDE's menu.
- a git plugin that will use the 'git' command to do operations. It should add it's own menu if the project's directory is a configured git repo.

Work autonomously and commit and pick the next task when finishing one task.