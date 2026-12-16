# PcKeyMapper

Key mapping for games on LineageOS for PCs. Keyboard keys and the mouse become touches on chosen places of
the game's window, the way the key mapping tools of the PC Android emulators work. Games like Call of Duty
Mobile only show their touch controls; with this app they are played with keyboard and mouse.

Platform signed priv-app in `system_ext`, Kotlin and Jetpack Compose for the settings, plain views for the
overlays. The mapping rules live in `core/` (plain Kotlin, no Android) and `src/` reads the device.

## What it does

- **Profile per game** (one per package name), saved on the device (`files/profiles/<package>.json`).
  Each profile can be turned on or off. The mapping starts by itself when that game has the focus and
  stops when it loses it.
- **Editor over the running game.** Open it with the shortcut (default `Ctrl + Shift + K`) or with
  *Edit layout* in the app. Add controls, drag them over the game's own buttons, drag the corner to
  resize, press keys to assign them, Save.
- **Controls**
  - *Tap*: a key or a mouse button taps a point. Press is touch down, release is touch up, so holding works.
  - *Joystick*: four keys (WASD by default, any keys) drag a finger around a center with a radius,
    diagonals included.
  - *Aim*: the mouse drags a camera finger that goes down in the middle of a region, with a sensitivity. The aim
    key (default `F1`, per profile) switches between aim mode (mouse captured, pointer hidden) and the normal
    mouse. Like BlueStacks, the finger goes down once and stays down for as long as the aim is on: every mouse
    event moves it at once, by the whole step, without rounding, and nothing stops it at the edge of the region,
    the window or the screen (its place may go negative or past the screen size), so a long turn never stalls
    and never starts a new touch. It lifts only when the aim is turned off, another camera takes the mouse (free
    look), the layout or the game changes or the key mapper stops; and, as a safety valve, when it drifts more
    than 28000 px from the window's corner (several full turns in one direction), it lifts and goes down again in
    the middle with the same step. The touch goes down a touch slop (12 px) behind the middle and crosses it with
    its first move, so the game does not eat the first small move. The aim key also works in a layout without an
    aim, while the aim is on, so the mouse can always be given back.
  - *Scroll*: a short drag of one finger, centered on a point, along one axis. Two keys (up or left, down or
    right) and the mouse wheel start it; a held key keeps scrolling. The length of one scroll (*Step*), the
    axis and its reversal (*Direction*) and whether the wheel takes part (*Wheel*) are set in the editor.
  - *Swipe*: one key press drags a finger from point A to point B in a set time (100, 200, 400 or 800 ms)
    and lifts it. Letting go early does not cut it short.
  - *Pinch*: two fingers on a horizontal line through a point move apart (zoom in) or together (zoom out),
    from two keys or the wheel (wheel up zooms in), then lift. A held key repeats.
  - *Free look*: a key held turns the mouse into a second camera on its own region. A finger goes down in
    the middle of the region and the mouse drags it with the sensitivity of this control (X and Y apart), with
    no edge, like the aim's finger. Letting go of the key lifts it. The normal aim lets its finger go meanwhile and picks up again after.
    If the mouse was not aiming, holding the key switches the aim on and letting go switches it back off.
  - *Layouts*: a profile holds one or more layouts, each a full set of controls (for example walking, driving,
    inventory). The *layout key* (`schemeKey`, F2 when the second layout is added) switches to the next one:
    everything the old layout held lets go, the new controls and key labels take over, and a short note with
    the layout name shows at the top of the game (it never takes a touch). The aim state stays as it was. A game
    always starts on its first layout. Old profiles load as one layout.
  - *Skill* (MOBA style cast): holding the key puts a finger on the skill button; the mouse pointer, seen
    from a *center point* (usually the character), drags it: the farther the pointer is from the center, the
    farther the finger is from the button, up to the circle's radius when the pointer is *range* away.
    Letting go of the key lifts the finger, which casts. An optional *cancel point* (the game's cancel button)
    takes the finger while the pointer is over that spot, and an optional cancel key does the same at once:
    the cast is dropped. The mouse comes to the app only while a skill key is held; the pointer stays visible.
  - *Gamepad*: buttons (`KEYCODE_BUTTON_*` and the pad's d-pad keys) and axes (triggers, the hat, sticks as
    on/off past 60%) are bindings like keys, in every *Set key* slot (press the button or push the axis). An
    *Analog stick* can be added to a *Joystick* (the finger distance from the center follows the deflection,
    with a 15% dead zone), to *Aim* and to *Free look* (the deflection is the camera speed). The aim key and
    the layout key stay keyboard keys.
  - Mouse buttons are mapped like keys (a tap control assigned to *Left click* fires while aiming).
  - *Drag to aim while held* (a tap option, on by default for a tap on a mouse button, off for a key or a
    gamepad button): while the button is held during the aim, the mouse drags the finger on the button instead
    of the aim's finger, like a drag shot in BlueStacks. Free Fire turns the camera from the finger on its fire
    button, so the player pulls down against the recoil while firing. The drag uses the aim's sensitivity (X
    and Y apart) and reaches up to half the window's short side from the button; there it stops growing but
    the finger stays down, so the shooting never stops. Letting go lifts the finger and the mouse moves the
    aim's finger again. With several such buttons held, the last one pressed takes the mouse.
  - Several fingers at once with stable pointer ids: moving with the joystick while aiming and firing.
- **Hint** at the top of the game window: which mode is on and how to open the editor. It fades by itself
  and has a close button; it can be turned off in the settings.
- **Key labels over the game**: while the mapping runs, each control shows its key on its place, as a small
  key cap. The overlay is not touchable (`FLAG_NOT_TOUCHABLE`), so injected touches go through it. It hides
  on pause, in the editor and when the game leaves the front. The strength is set in the app
  (*Keys over the game*, 0 to 100 in steps of 10, 0 is off; `labelOpacity` in `settings.json`, default 70).
- **Hide keyboard and mouse from this game** (switch on the game card, off by default, `hideInput` in the
  profile file): some games detect a physical keyboard and mouse and switch to their own controls. With it
  on, while the mapping runs, the game is told there is no keyboard or mouse and none of their events reach
  it (the system keys, Meta, Alt, volume and power, still work). Touches, aiming and the shortcuts keep
  working, and outside aim the mouse is turned into touches at the pointer (left button, drag and wheel), so
  menus still work. It ends on pause, in the editor and when the game leaves the front. The app writes the
  secure setting `pc_keymapper_hide_uid` (the game's uid); `PcTabletModeController` and the input dispatcher
  read it. Without the matching system change the switch does nothing.
- **Mouse clicks as touch** (switch on the game card, off by default, `mouseTouch` in the profile file): for
  games that ignore the mouse and only take touches. While the mapping runs, outside aim, the left button
  becomes one finger at the pointer (click = tap, drag = swipe), next to the fingers of the mapped keys. The
  game does not get the left click as a mouse click too. The right and middle buttons, the wheel and the
  pointer moving stay a mouse; a scroll control with *Wheel* still takes the wheel. The cursor stays on the
  screen, and the aim takes the mouse as always. It ends on pause, in the editor, when the game leaves the
  front, when the switch goes off and when the service stops; a finger still down goes up then.
- **Settings** (the app): the list of games with a profile, on/off, sensitivity, the shortcuts, export and
  import of a profile as a `.keymap.json` file. On a wide window the mapping switch and the shortcuts sit in
  a column on the left and the games are cards in a grid on the right, with each game's icon.

Shortcuts (changeable in the settings): `Ctrl + Shift + K` opens or closes the editor, `Ctrl + Shift + M`
pauses or resumes the mapping of the game in front. The shortcut keys never reach the game.

## How to use

1. Open **Key Mapper** and turn *Key mapping* on (it switches its accessibility service on).
2. *Add game*, pick the game. It opens and the editor appears over it. Or open the game yourself and press
   `Ctrl + Shift + K`.
3. *Joystick*, *Tap* and *Aim* add a control. Drag it over the game's button or stick, drag the corner to
   resize. *Set key* asks for the key of the selected control (the four directions in turn for a joystick;
   for a tap you can click a mouse button instead). *Aim key* sets the key that toggles the aim.
   *Sens -* and *Sens +* change the sensitivity of the selected aim control. The *Axis* button picks what they
   change: X, Y or both (the aim label shows `x` and `y`).
   *Repeat* (with a tap selected) turns on autofire: off, 50, 100 or 200 ms. While the key is held, the finger
   goes down and up again at that interval (with *Drag to aim*, each new touch starts on the button again).
   *Drag to aim* (with a tap selected) turns the drag shot on or off for that tap. `Delete` removes a control.
   *Scroll* adds a scroll control: drag it to the place to scroll (a list, a map), *Set key* asks for the two
   keys, *Step -* and *Step +* (or the corner) change how far it scrolls, *Direction* picks vertical or
   horizontal and whether it is reversed, *Wheel* lets the mouse wheel scroll there. With no scroll control
   the wheel keeps doing what it did (a short swipe at the pointer while the mouse is hidden, a mouse wheel
   with *Mouse clicks as touch*).
   *Swipe* adds a swipe: the ring with the dot is where the finger starts, the ring with the arrow is where
   it ends. Drag the body to move both, drag the arrow end to change only B, *Set key* asks for the key and
   *Time* cycles how long the drag takes.
   *Pinch* adds a pinch zoom: the big circle is how far the fingers reach, the small one where they start;
   *Step -* and *Step +* set how much of the way they travel, the corner resizes the circle, *Set key* asks
   for the zoom in and zoom out keys and *Wheel* lets the wheel zoom (off by default, so it does not
   fight a scroll control for the wheel; with several controls on the wheel, the first one gets it).
   *Free look* adds a free look region: drag it over the camera area of the game, *Set key* asks for the
   key to hold (Left Alt by default), *Sens -*, *Sens +* and *Axis* work as for *Aim*.
   *New layout* adds an empty layout and opens it; the first button of that row (*Layout 1 of 2: name*)
   goes to the next layout to edit; *Rename layout* asks for a name (type it, Enter saves, Esc cancels);
   *Delete layout* removes the open one (the last one cannot be deleted); *Layout key* sets the key that
   switches layouts while playing. Up to 8 layouts. In the file, one unnamed layout is still saved as
   `controls`; more are saved as `schemes: [{name, controls}]` and `schemeKey` (version stays 1, both read).
   *Gamepad*: with the control selected, *Set key* also takes a gamepad button or a pushed axis (a trigger
   or the hat gives `Pad LT`, `Pad D-pad X-`). *Analog stick* (joystick, aim, free look) then waits for you to
   move a stick of the gamepad: the left or right stick picks its two axes. A joystick with a stick follows the
   deflection (a small push is a small step of the finger); the keys of the same joystick keep working.
   *Skill* adds a skill: drag the big circle over the skill button of the game (the corner sets how far the
   finger can go), *Set key* asks for the skill key and then, optionally, the cancel key (Esc keeps only the
   first). *Center point* and *Cancel point* wait for a click on the game to place the cross (center, usually
   the character) and the ring with the X (the cancel button); *No cancel point* removes the ring. *Step -* and
   *Step +* change the pointer distance that stands for the full reach.
4. *Keys over the game* in the settings sets how strongly the keys show on the controls while you play
   (slide to *Off* to hide them). They never take a touch and go away when you pause.
5. *Save*. The mapping is live. Press the aim key to capture the mouse, press it again to get it back.

## Technical decisions

Everything below was checked in this tree's source (frameworks/base and frameworks/native), not assumed.

### Injecting touches: `InputManager.injectInputEvent`, not uinput

The app is platform signed, so it holds `INJECT_EVENTS`. The engine produces frames (which finger goes
down, moves or up, with the full list of fingers) and `TouchInjector` turns each into one multi-pointer
`MotionEvent` (`SOURCE_TOUCHSCREEN`, `TOOL_TYPE_FINGER`, `ACTION_POINTER_DOWN/UP` with the pointer index,
pointer ids chosen by the engine and kept from down to up), injected asynchronously on the default display.

Why not a virtual touchscreen through uinput: it needs a native helper with access to `/dev/uinput`,
sepolicy, a display association for the new device and a build of C++ code, for the same result. The
dispatcher treats an injected touch like a real one: the game receives ordinary fingers. Injected events
get the virtual device id (-1, `VIRTUAL_KEYBOARD_ID` in `InputDispatcher::injectInputEvent`), so the dispatcher
keeps their touch state apart from the real touchscreen's and the mouse's, and they work together.

### The aim finger past the screen edge

The held aim finger may move to coordinates outside the window and the display. Read in this tree, nothing on
the path of an injected touch clamps or drops them:

- `InputManagerGlobal.injectInputEvent` and `InputManagerService.injectInputEventToTarget` check the permission
  and the mode only; `nativeInjectInputEvent` copies the `MotionEvent` as it is.
- `InputDispatcher::injectInputEvent` checks the action, the pointer count and the pointer ids
  (`validateMotionEvent`), never the coordinates. `transformMotionEntryForInjectionLocked` maps them from the
  logical display to the display space with an affine transform, which keeps a point outside outside. Injected
  events skip the accessibility input filter (it is on the `notifyMotion` path only), so the app's own mouse
  capture does not see its touches. The stream checks (`InputVerifier`, on injection and in `InputPublisher`)
  look at the actions and the pointer ids; the coordinates are not passed on to them.
- `findTouchedWindowTargets` hit-tests a touch only on its first down (and the down of each new finger). A move
  goes to the windows that hold its pointer, whatever its place; only a `SLIPPERY` window lets a single finger
  move to another window, and a point off the display finds none. The window transform is applied when the event
  is sent, again without clamping.
- `PointerCoords` are 32-bit floats from end to end. The finger's place is kept as a double and turned into a
  float only for each event, so rounding never piles up; at 28000 px a float is still exact to about 1/500 px.
  Past that bound the finger goes down again in the middle (`LookFinger.DRIFT_LIMIT_PX`), which keeps the screen
  coordinates inside 16 bits even for a window placed a 4K screen's width away from the screen's corner.

### Capturing keys and mouse while the game keeps the focus: an accessibility service

- **Keys**: `AccessibilityService.onKeyEvent` with `FLAG_REQUEST_FILTER_KEY_EVENTS` sees every key before
  the game and returns true to consume it (`KeyboardInterceptor`). Mapped keys, the aim key and the
  shortcuts are consumed; every other key reaches the game.
- **Mouse**: `AccessibilityServiceInfo.setMotionEventSources(SOURCE_MOUSE)` makes
  `AccessibilityInputFilter` (the `FLAG_FEATURE_INTERCEPT_GENERIC_MOTION_EVENTS` stage) hand every mouse
  event to the service and keep it from the rest of the system. The app turns this on only while the aim
  is on, a skill is held, the mouse is hidden or *Mouse clicks as touch* is on, so in normal mouse mode the
  game gets the mouse untouched. Relative movement comes from
  `AXIS_RELATIVE_X/Y` (set for every mouse event by `CursorInputMapper` and kept by `PointerChoreographer`),
  so the screen edge does not stop the aim. Button presses are `ACTION_BUTTON_PRESS/RELEASE`. While aiming the
  app also asks for `SOURCE_MOUSE_RELATIVE`: a game that requests pointer capture itself gets the mouse as
  relative events of that source, and the aim then keeps working (those events only aim, they have no place on
  the screen).
- **Mouse clicks as touch** (`MouseTouchRouter`): the system hands over the whole mouse source, never one
  button. A press that starts on the left button becomes the mouse finger of the engine (`MOUSE_TOUCH_ID`, past
  the ids of the mapped fingers); any other press, the hover and the wheel go back to the game with
  `InputManager.injectInputEvent`, unchanged. Injected events skip the accessibility filter, so they are not
  taken again. The dispatcher files every injected event under one device (`VIRTUAL_KEYBOARD_ID`), the
  mapped fingers included, and a mouse press there would end the fingers' gesture: so nothing is handed on
  while a finger is down (the hover and the wheel are dropped meanwhile, and a press that starts then is
  dropped up to its release). When the mode ends, or the aim starts, the mouse finger goes up and a press
  handed on is cancelled.
- **Raw mouse**: while aiming the app calls `InputManager.setMouseScalingEnabled(false, display)`
  (`SET_POINTER_SPEED`), so the pointer acceleration does not bend the aim.
- **Pointer hidden**: the consumed mouse still moves the cursor drawn by the system, and nothing but
  `InputManagerInternal` could hide it. That needs one small framework change (below).
- **Giving the mouse back**: the mouse source, the hidden cursor and the raw mouse are worked out again from the
  state of the session (`SessionController.syncInput`) after every key, every mouse event, pause, the editor, the
  game starting or stopping (focus gone, another app, the profile changed) and on every refresh (window events
  and the one second poll), so a change that was missed mends itself. A source change is remembered only once
  the system took it. The cursor and the mouse speed belong to the display and outlive the app: the service puts
  them back when it starts (a run that died while aiming), when it stops or is destroyed, and from its uncaught
  exception handler before the process dies.
- **Fingers on the way out**: stopping, pausing, leaving the game and switching layouts lift every finger with
  ordinary ups. The uncaught exception handler first cancels the fingers still down (`TouchInjector.cancelOpen`,
  one `ACTION_CANCEL` with the pointers of the last frame), so a held fire button does not keep firing. It also
  keeps later touches working: the dispatcher checks one stream of injected events per display for all injecting
  apps (`InputVerifier` in `InputDispatcher::shouldRejectInjectedMotionLocked`) and refuses a new down while an
  old stream still has pointers down. A process killed outright (no handler runs) can still leave a stream open.
- **Firing while aiming**: a mouse button (any of them), a key or a gamepad trigger on a tap puts its own finger on
  the button and keeps it there while held, next to the aim's finger, as pointers of one stream
  (`ACTION_POINTER_DOWN/UP` with stable ids). With *Drag to aim while held* (`dragAim` in the profile file; absent
  or null follows the binding: on for a mouse button, off otherwise, so old files load as before plus the drag on
  mouse buttons) the mouse moves go to that finger alone (`DragShot`, picked in `KeyMapEngine.onMouseMove` by the
  latest press, `ControlHandler.dragOrder`), and the aim's finger stays down and still; otherwise the mouse keeps
  moving the aim's finger. The drag starts on the button (no slop nudge, unlike the aim's finger) and its offset
  is clamped to a circle of `TapControl.DRAG_REACH` (half the window's short side) around the button: what
  BlueStacks does at the limit is not documented, so the finger is never lifted there and moving back answers at
  once. Aim off, pause, leaving the game and a crash (the cancel above) lift the dragged finger like any other.
  The mouse's side buttons (back and forward) also reach the system as `KEYCODE_BACK` and
  `KEYCODE_FORWARD` key events of the mouse source (`synthesizeButtonKeys` in `CursorInputMapper`), which the key
  filter of the service does not see (it takes keyboard sources only), so the game gets Back too: map the left,
  right or middle button for fire and scope.

Why not pointer capture (`View.requestPointerCapture`): `InputDispatcher::requestPointerCapture` ignores the
request unless the window asking is the focused one (`InputDispatcher.cpp`, "window does not have focus").
An overlay would have to take the focus from the game, and games that pause when their window loses the
focus would pause. The accessibility route keeps the game focused.

Why not a touchable overlay that eats the mouse: a targeted or untargeted injected touch is hit-tested
against windows by position, so a touchable overlay on top of the game would receive the injected fingers.

The app turns its own accessibility service on through `WRITE_SECURE_SETTINGS` (listed in
`etc/privapp-permissions-pckeymapper.xml`). While it is on, Android reports accessibility as enabled.

### Overlays: `TYPE_ACCESSIBILITY_OVERLAY`

Windows of this type, added from the accessibility service, sit at layer 31 in `WindowManagerPolicy`, above
the navigation bar and taskbar (24) and any app window, in fullscreen and in freeform (desktop mode), and
need no overlay permission. The editor covers the display, never takes the focus (the game keeps it and
keys reach the editor through the service) and is touchable; the hint is a small window that lets touches
through while the mouse is captured.

Colors: the settings screen follows the system theme (`KeyMapperTheme` wraps it in a `Surface`, so text outside
a card also gets the scheme's content color). The overlays sit over a game, so they do not follow the theme:
each piece of text is on its own dark scrim (toolbar, hint) or has a dark outline (control labels), and the
editor's buttons use the dark device theme. The colors are in `OverlayColors`.

### Gamepad input path (read in this tree's frameworks/base and frameworks/native)

- **Buttons** reach `onKeyEvent` like the keyboard. A gamepad device gets the `KEYBOARD`, `DPAD` and `GAMEPAD`
  classes in `InputDevice.cpp`, so `KeyboardInputMapper` makes its key events with the source
  `SOURCE_KEYBOARD | SOURCE_DPAD | SOURCE_GAMEPAD`, and `AccessibilityInputFilter.getEventStreamState` accepts
  them (`isFromSource(SOURCE_KEYBOARD)`), then `KeyboardInterceptor` hands them to the service. The session
  tells a pad button from a key by `isFromSource(SOURCE_GAMEPAD)`.
- **Sticks, triggers and the hat** are generic motion events of `SOURCE_JOYSTICK` (`JoystickInputMapper`).
  `AccessibilityServiceInfo.setMotionEventSources` accepts `SOURCE_JOYSTICK`, and
  `anyServiceWantsGenericMotionEvent` matches it, so `onMotionEvent` gets them while the app asks for it: only
  while the layout reads an axis, or while the editor is open to assign one. They are consumed, not
  observed: the game does not see the pad meanwhile (observing is `setObservedMotionEventSources`, hidden and
  flagged, not used).
- Not run on a real gamepad yet (no device was available).

### The engine tick is on demand

Autofire, gestures and a gamepad stick that turns the camera run on a 15 ms tick (30 ms when the layout has no
autofire or gesture). The aim does not use the tick: each mouse event moves its finger right away, and the finger
has no idle lift. The tick starts after an input that made a handler active (`ControlHandler.isActive`: autofire
key held, gesture running, stick deflected) and stops by itself when every handler is idle, so a profile with
gesture controls does not wake the device 66 times a second while nothing happens.

### Which game is in front, and where

`ActivityTaskManager.getTasks` (`REAL_GET_TASKS`): the focused, visible standard task of the default
display, with `topActivityMainWindowFrame` (the window without the caption) or the task bounds. Controls
are saved as fractions of that window, so a profile follows the window when it moves or is resized (the
service looks again on every accessibility window event and once a second while a profile is enabled).

### Framework change (separate commit, local branch `keymapper` of frameworks/base, not pushed)

`Input: let a privileged app hide the mouse pointer of a display`: `IInputManager.setMousePointerVisible`
and `InputManager.setMousePointerVisible(visible, displayId)`, guarded by `SET_POINTER_SPEED` like
`setMouseScalingEnabled`, calling the existing per display `pointerIconVisible` of
`InputManagerService`. Java and AIDL only. The app calls it by name, so on an image without the commit
everything works and only the cursor stays on screen while aiming. The hidden state belongs to the display:
the app sets it back when the aim ends, the game loses the focus, the service stops or starts again, and before
the app process dies of an exception.

## Files

```
core/src/.../core/   Keys (key codes, hotkeys, bindings), Geometry, Control (tap, joystick, aim, free look, skill, scroll), Gestures (timed fingers: glide, scroll, swipe, pinch),
                     Engine (touch surface, pointer ids, handlers, KeyMapEngine), Profile (with layouts),
                     MiniJson, ProfileCodec (profile and settings files)
src/.../             KeyMapperService (accessibility service), SessionController (what runs now),
                     TouchInjector, MouseTouchRouter, PointerControl, InputHider, GameWindowTracker, KeyMapperStore, ServiceEnabler,
                     EditorOverlay, HintOverlay, SchemeToast, LabelsOverlay, ControlLabels, BindingLabels, MainActivity, ui/ (Compose settings)
etc/                 privapp permissions
tools/typecheck.sh   compiles core and src on the host, no Android build
```

## Checking without a build

`tools/typecheck.sh` compiles `core/` and `src/` with the tree's Kotlin compiler and Compose plugin against
the androidx jars and the framework jar of an earlier build (`out/soong/.intermediates`, or the directory in
`$KEYMAPPER_JARS` holding `framework.jar` and `kotlinx_coroutines.jar`). `core/` is compiled first as its own
module, the way Soong builds it, so a smart cast that only works inside one module fails here as it would in
the build. It builds no APK.

## Limits

- Needs the accessibility service on. Some games or anti-cheat checks look at it.
- One display (the default one). The wheel only reaches the mapping while the mouse is aiming, hidden from the game or turned into touches; a scroll control then takes it, and without one it is a short swipe at the pointer (mouse hidden only).
- Injected touches go to whatever is under the finger: a window of another app over the game would get them.
- With the keyboard and mouse hidden, the mouse turns into one finger outside aim: left button = touch (click = tap, drag = swipe), wheel = a short swipe at the pointer. The other buttons do nothing outside aim.
- With *Mouse clicks as touch*, while a mapped key holds a finger down, the game gets no right or middle click,
  wheel or hover; a right drag that started before a mapped key goes down may be cut short.
- The pointer is hidden only with the frameworks/base commit; without it the cursor stays visible.
- While aiming, a real touchscreen still reaches the game; the keyboard mapped keys do not.
- Written without access to a device build: see CLAUDE.md for what has not been run.
