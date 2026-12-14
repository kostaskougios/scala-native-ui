// Calendar view — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.
//
// AppKit has no calendar view (probe-verified: the NSCalendarView header is
// absent from every SDK and the class is not registered at runtime), so the
// bridge builds one from a composite widget (the same trick the rating control
// uses): a container view holding a month header (previous / next buttons and
// a month label), a row of weekday labels, and a 7×6 grid of day buttons. The
// container is the widget on screen — the handle is the container — and each
// day button reports its click through the target/action mechanism, tagged
// with its 0-based cell index so one action method serves every cell.
//
// The grid is laid out by deterministic Gregorian arithmetic (probe-verified,
// no locale and no current-date dependency): the first of the displayed month
// sits in the cell matching its weekday (weeks start on Sunday), the cells
// around it fill with the neighbouring months' days, and 42 cells cover any
// month. The selected day is the cell whose date matches the remembered
// instant, drawn in the pushed-on state (NSButtonTypePushOnPushOff,
// probe-verified to persist through setState: and sendAction:).
//
// A day click is a date change: the target remembers the selected instant, and
// the click reports both the instant it replaced and the new one through the
// shared date-change dispatch (the g_dates table and osui_fire_date_change),
// the same route the date picker takes — a calendar pick is a date change.
// Clicking a grey (neighbouring-month) day selects it and moves the display to
// its month. Month navigation (previous / next) only moves the display; it
// reports nothing. The dates are carried as epoch milliseconds, which
// round-trip exactly through NSDate — the same contract the date picker
// carries.
//
// Lifetime: the target is created with alloc/init and released by the disposal
// module when the calendar goes (this module is compiled without ARC); the
// addressed subviews (the day buttons, the header widgets, the weekday labels)
// are retained by the target's arrays and by the container, and go with them.
// The container holds its subviews and the buttons hold their target as weak
// `assign` references, so the target outlives nothing it serves.

#include "osui_internal.h"
#include "osui_jni.h"

// The grid: 7 columns (weeks start on Sunday) × 6 rows = 42 cells, enough for
// any month whatever its first weekday and length.
static const NSInteger kCalendarCells = 42;
static const NSInteger kCalendarColumns = 7;

// Fixed English names, so the header and the weekday row never depend on the
// user's locale (the month arithmetic below is locale-independent too).
static NSString *const kCalendarMonthNames[12] = {
  @"January",   @"February", @"March",    @"April",   @"May",      @"June",
  @"July",      @"August",   @"September", @"October", @"November", @"December"
};
static NSString *const kCalendarWeekdayNames[7] = {
  @"Su", @"Mo", @"Tu", @"We", @"Th", @"Fr", @"Sa"
};

// The epoch-millis <-> NSDate conversion (both directions round-trip exactly;
// the same contract the date picker carries).
static NSDate *osui_calendar_date(jlong millis) {
  return [NSDate dateWithTimeIntervalSince1970:(double)millis / 1000.0];
}

// The instant's local midnight, as epoch milliseconds: the key the selected
// day is matched on, so a picked instant highlights its day whatever time of
// day it carries.
static jlong osui_calendar_midnight_millis(long long millis) {
  NSCalendar *cal =
      [[NSCalendar alloc] initWithCalendarIdentifier:NSCalendarIdentifierGregorian];
  NSDate *date = osui_calendar_date(millis);
  NSDateComponents *comps =
      [cal components:(NSCalendarUnitYear | NSCalendarUnitMonth | NSCalendarUnitDay |
                      NSCalendarUnitHour | NSCalendarUnitMinute | NSCalendarUnitSecond |
                      NSCalendarUnitNanosecond)
             fromDate:date];
  comps.hour = 0;
  comps.minute = 0;
  comps.second = 0;
  comps.nanosecond = 0;
  NSDate *midnight = [cal dateFromComponents:comps];
  [cal release];
  if (!midnight) return 0;
  return (jlong)([midnight timeIntervalSince1970] * 1000.0);
}

@interface OsuiCalendarTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h millis:(long long)v container:(NSView *)c;

/// Moves the display to the given month (both 1-based), rolling the year over
/// at the boundaries, and redraws.
- (void)showMonth:(int)year month:(int)month;
/// Moves the display one month back / forward; reports nothing.
- (void)showPreviousMonth;
- (void)showNextMonth;
/// Moves the selection to `millis` (silently) and the display to its month.
- (void)selectMillis:(long long)millis;
/// Repositions every subview from the container's current bounds.
- (void)layoutSubviews;
/// Repaints the header and the grid to reflect the month and the selection.
- (void)osuiRedraw;

/// The real AppKit action methods: sent when the user clicks a header or a
/// day button.
- (void)osuiPrevAction:(NSButton *)sender;
- (void)osuiNextAction:(NSButton *)sender;
- (void)osuiDayAction:(NSButton *)sender;

/// The container the widget lives in; an `assign` reference — the container's
/// lifetime belongs to its parent and to the disposal module, which releases
/// the target before the container goes.
@property(nonatomic, assign) NSView *container;
/// The displayed month; both 1-based (1 = January).
@property(nonatomic) int year;
@property(nonatomic) int month;
/// The selected instant, as epoch milliseconds; a click reports it and a
/// programmatic write keeps it in step.
@property(nonatomic) long long selectedMillis;
/// The number of grey cells before the first of the displayed month; computed
/// on every redraw.
@property(nonatomic) NSInteger leadingBlanks;
/// The Gregorian calendar every date computation runs on.
@property(nonatomic, retain) NSCalendar *calendar;
/// The first instant of the displayed month (local midnight of its first day).
@property(nonatomic, retain) NSDate *firstOfMonth;
/// The 42 day buttons, in cell order; the target redraws them to reflect the
/// month and the selection.
@property(nonatomic, retain) NSMutableArray<NSButton *> *dayButtons;
/// The 7 weekday labels, in column order; repositioned on every layout.
@property(nonatomic, retain) NSMutableArray<NSTextField *> *weekdayLabels;
/// The header widgets: the month label and the previous / next buttons.
@property(nonatomic, retain) NSTextField *monthLabel;
@property(nonatomic, retain) NSButton *prevButton;
@property(nonatomic, retain) NSButton *nextButton;
/// The user's enabled intent; the container (a plain NSView) has no native
/// disabled state of its own, so it is applied to every button and remembered.
@property(nonatomic) BOOL enabled;
@end

@implementation OsuiCalendarTarget

- (instancetype)initWithHandle:(jlong)h millis:(long long)v container:(NSView *)c {
  if (self = [super init]) {
    self->handle = h;
    self.container = c;
    self.enabled = YES;
    self.selectedMillis = v;
    _calendar = [[NSCalendar alloc]
        initWithCalendarIdentifier:NSCalendarIdentifierGregorian];

    // The display starts on the picked instant's month.
    NSDate *date = osui_calendar_date(v);
    NSDateComponents *comps =
        [_calendar components:(NSCalendarUnitYear | NSCalendarUnitMonth) fromDate:date];
    _year = (int)comps.year;
    _month = (int)comps.month;
    _leadingBlanks = 0;

    [self buildUI];
    [self showMonth:_year month:_month];   // computes firstOfMonth, lays out, redraws
  }
  return self;
}

// Releases what the target owns. The disposal module releases the target when
// the calendar is disposed; the subviews go with the container.
- (void)dealloc {
  [_dayButtons release];
  [_weekdayLabels release];
  [_monthLabel release];
  [_prevButton release];
  [_nextButton release];
  [_calendar release];
  [_firstOfMonth release];
  [super dealloc];
}

// Builds every subview: the header, the weekday row and the 42 day buttons.
// The frames are placeholders — layoutSubviews positions them from the
// container's bounds — and the initial paint happens in showMonth:.
- (void)buildUI {
  _dayButtons = [[NSMutableArray alloc] init];
  _weekdayLabels = [[NSMutableArray alloc] init];

  // The header: previous / month label / next.
  _prevButton = [[NSButton alloc] initWithFrame:NSZeroRect];
  [_prevButton setTitle:@"\u2039"];   // ‹
  [_prevButton setButtonType:NSButtonTypeMomentaryPushIn];
  [_prevButton setBezelStyle:NSBezelStylePush];
  [_prevButton setTag:-1];
  [_prevButton setTarget:self];
  [_prevButton setAction:@selector(osuiPrevAction:)];
  [_container addSubview:_prevButton];

  _monthLabel = [[NSTextField alloc] initWithFrame:NSZeroRect];
  [_monthLabel setEditable:NO];
  [_monthLabel setSelectable:NO];
  [_monthLabel setBordered:NO];
  [_monthLabel setBezeled:NO];
  [_monthLabel setDrawsBackground:NO];
  // An `NSTextField` built in code without a colour keeps the toolkit's fixed
  // default — a dark glyph that vanishes on a dark-mode surface. `labelColor`
  // adapts: dark in light mode, light in dark mode.
  [_monthLabel setTextColor:[NSColor labelColor]];
  [_monthLabel setAlignment:NSTextAlignmentCenter];
  [_monthLabel setFont:[NSFont boldSystemFontOfSize:13]];
  [_container addSubview:_monthLabel];

  _nextButton = [[NSButton alloc] initWithFrame:NSZeroRect];
  [_nextButton setTitle:@"\u203a"];   // ›
  [_nextButton setButtonType:NSButtonTypeMomentaryPushIn];
  [_nextButton setBezelStyle:NSBezelStylePush];
  [_nextButton setTag:-2];
  [_nextButton setTarget:self];
  [_nextButton setAction:@selector(osuiNextAction:)];
  [_container addSubview:_nextButton];

  // The weekday row: one label per column, fixed titles.
  for (NSInteger c = 0; c < kCalendarColumns; c++) {
    NSTextField *label = [[NSTextField alloc] initWithFrame:NSZeroRect];
    [label setEditable:NO];
    [label setSelectable:NO];
    [label setBordered:NO];
    [label setBezeled:NO];
    [label setDrawsBackground:NO];
    // An `NSTextField` built in code without a colour keeps the toolkit's fixed
    // default — a dark glyph that vanishes on a dark-mode surface. `labelColor`
    // adapts: dark in light mode, light in dark mode.
    [label setTextColor:[NSColor labelColor]];
    [label setAlignment:NSTextAlignmentCenter];
    [label setFont:[NSFont systemFontOfSize:10]];
    [label setStringValue:kCalendarWeekdayNames[c]];
    [_weekdayLabels addObject:label];
    [_container addSubview:label];
  }

  // The day grid: one button per cell, tagged with its 0-based index, so one
  // action method serves every cell. Push-on-push-off so the selected day can
  // be drawn in the pushed-on state.
  for (NSInteger i = 0; i < kCalendarCells; i++) {
    NSButton *day = [[NSButton alloc] initWithFrame:NSZeroRect];
    [day setButtonType:NSButtonTypePushOnPushOff];
    [day setBezelStyle:NSBezelStyleSmallSquare];
    [day setTag:i];
    [day setTarget:self];
    [day setAction:@selector(osuiDayAction:)];
    [_dayButtons addObject:day];
    [_container addSubview:day];
  }
}

- (void)showMonth:(int)year month:(int)month {
  // Roll the year over at the boundaries, so any offset is a valid month.
  while (month < 1) { month += 12; year -= 1; }
  while (month > 12) { month -= 12; year += 1; }
  self.year = year;
  self.month = month;

  NSDateComponents *fc = [[NSDateComponents alloc] init];
  fc.year = year;
  fc.month = month;
  fc.day = 1;
  self.firstOfMonth = [_calendar dateFromComponents:fc];
  [fc release];

  [self layoutSubviews];
  [self osuiRedraw];
}

- (void)showPreviousMonth {
  [self showMonth:self.year month:self.month - 1];
}

- (void)showNextMonth {
  [self showMonth:self.year month:self.month + 1];
}

- (void)selectMillis:(long long)millis {
  self.selectedMillis = millis;
  // The display follows the pick: move to the instant's month if it is not
  // already showing it.
  NSDate *date = osui_calendar_date(millis);
  NSDateComponents *comps =
      [_calendar components:(NSCalendarUnitYear | NSCalendarUnitMonth) fromDate:date];
  if ((int)comps.year != self.year || (int)comps.month != self.month) {
    [self showMonth:(int)comps.year month:(int)comps.month];
  } else {
    [self osuiRedraw];
  }
}

- (void)layoutSubviews {
  if (!self.container) return;
  NSRect bounds = [self.container bounds];
  CGFloat w = bounds.size.width;
  CGFloat h = bounds.size.height;

  const CGFloat headerH = 28;
  const CGFloat weekdayH = 20;
  const CGFloat inset = 8;

  // The header, along the top: previous / month label / next.
  [_prevButton setFrame:NSMakeRect(inset, h - headerH + 4, 24, headerH - 8)];
  CGFloat labelW = w > 80 ? w - 80 : 0;
  [_monthLabel setFrame:NSMakeRect(40, h - headerH + 4, labelW, headerH - 8)];
  CGFloat nextX = w - inset - 24;
  if (nextX < inset) nextX = inset;
  [_nextButton setFrame:NSMakeRect(nextX, h - headerH + 4, 24, headerH - 8)];

  // The weekday row, one label per column.
  CGFloat colW = w / (CGFloat)kCalendarColumns;
  CGFloat weekdayY = h - headerH - weekdayH;
  for (NSInteger c = 0; c < kCalendarColumns; c++) {
    [[self.weekdayLabels objectAtIndex:c]
        setFrame:NSMakeRect(c * colW, weekdayY, colW, weekdayH)];
  }

  // The day grid, 7 columns × 6 rows filling the rest; row 0 at the top
  // (AppKit's origin is the bottom-left, so the rows stack upwards).
  CGFloat gridH = h - headerH - weekdayH;
  if (gridH < 0) gridH = 0;
  CGFloat rowH = gridH / 6.0;
  for (NSInteger r = 0; r < 6; r++) {
    for (NSInteger c = 0; c < kCalendarColumns; c++) {
      NSInteger cell = r * kCalendarColumns + c;
      [[self.dayButtons objectAtIndex:cell]
          setFrame:NSMakeRect(c * colW, (5 - r) * rowH, colW, rowH)];
    }
  }
}

- (void)osuiRedraw {
  if (self.month < 1 || self.month > 12 || !self.firstOfMonth) return;

  [_monthLabel setStringValue:
      [NSString stringWithFormat:@"%@ %d", kCalendarMonthNames[self.month - 1], self.year]];

  // The first of the month's weekday (1 = Sunday .. 7 = Saturday) decides how
  // many grey cells precede it.
  NSDateComponents *fc = [_calendar components:NSCalendarUnitWeekday fromDate:self.firstOfMonth];
  self.leadingBlanks = fc.weekday - 1;

  long long selectedDay = osui_calendar_midnight_millis(self.selectedMillis);
  for (NSInteger i = 0; i < kCalendarCells; i++) {
    NSDate *cellDate = [_calendar dateByAddingUnit:NSCalendarUnitDay
                                             value:(i - self.leadingBlanks)
                                            toDate:self.firstOfMonth
                                           options:0];
    if (!cellDate) continue;
    NSButton *button = [self.dayButtons objectAtIndex:i];
    NSInteger day = [_calendar components:NSCalendarUnitDay fromDate:cellDate].day;
    [button setTitle:[NSString stringWithFormat:@"%ld", (long)day]];
    BOOL isSelected =
        ((long long)([cellDate timeIntervalSince1970] * 1000.0) == selectedDay);
    [button setState:(isSelected ? NSControlStateValueOn : NSControlStateValueOff)];
    [button setEnabled:self.enabled];
  }
}

// AppKit calls this when the user clicks the previous / next header button:
// the display moves a month; nothing is reported (the selection did not move).
- (void)osuiPrevAction:(NSButton *)sender {
  (void)sender;
  [self showPreviousMonth];
}

- (void)osuiNextAction:(NSButton *)sender {
  (void)sender;
  [self showNextMonth];
}

// AppKit calls this when the user clicks a day button. The button's tag is its
// 0-based cell index; the cell's date is the first of the month plus the cell
// offset. The click is a date change: it reports the instant it replaced and
// the new one. A grey day belongs to a neighbouring month, so the display
// moves to it.
- (void)osuiDayAction:(NSButton *)sender {
  if (![sender isKindOfClass:[NSButton class]]) return;
  NSInteger tag = [sender tag];
  if (tag < 0 || tag >= kCalendarCells) return;
  if (!self.firstOfMonth) return;

  NSDate *cellDate = [_calendar dateByAddingUnit:NSCalendarUnitDay
                                           value:(tag - self.leadingBlanks)
                                          toDate:self.firstOfMonth
                                         options:0];
  if (!cellDate) return;

  long long previous = self.selectedMillis;
  long long current = (long long)([cellDate timeIntervalSince1970] * 1000.0);
  self.selectedMillis = current;

  NSDateComponents *comps =
      [_calendar components:(NSCalendarUnitYear | NSCalendarUnitMonth) fromDate:cellDate];
  if ((int)comps.year != self.year || (int)comps.month != self.month) {
    [self showMonth:(int)comps.year month:(int)comps.month];
  } else {
    [self osuiRedraw];
  }

  osui_fire_date_change(self->handle, (jlong)previous, (jlong)current);
}

@end

// The target for the calendar with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiCalendarTarget *osui_calendar_target(jlong handle) {
  if (!g_calendarTargets) return NULL;
  OsuiCalendarTarget *t = g_calendarTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiCalendarTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Calendar view JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nCalendarCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSView *container = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      container = [[NSView alloc] initWithFrame:frame];
      jlong handle = (jlong)(intptr_t)container;

      // A fresh calendar selects the current instant and shows its month.
      long long now = (long long)([[NSDate date] timeIntervalSince1970] * 1000.0);
      OsuiCalendarTarget *target =
          [[OsuiCalendarTarget alloc] initWithHandle:handle millis:now container:container];

      if (!g_calendarTargets) g_calendarTargets = [[NSMutableDictionary alloc] init];
      g_calendarTargets[[NSNumber numberWithLongLong:handle]] = target;

      osui_attach_view(parentView, container);
    }
  });
  return (jlong)(intptr_t)container;
}

// The selected instant, as epoch milliseconds: read straight off the target
// (which remembers it).
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nCalendarGetSelectedDate(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block jlong v = 0;
  osui_on_main(^{
    OsuiCalendarTarget *target = osui_calendar_target(handle);
    if (target) v = (jlong)target.selectedMillis;
  });
  return v;
}

// Moves the selection without firing an event (a programmatic write is silent,
// like every other one here) and moves the display to the instant's month.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetSelectedDate(JNIEnv *env,
    jobject thiz, jlong handle, jlong millis) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiCalendarTarget *target = osui_calendar_target(handle);
      if (!target) return;
      [target selectMillis:(long long)millis];
    }
  });
}

// The container is a plain NSView, which has no native disabled state, so the
// user's enabled intent is applied to every button and remembered on the
// target (the same trick the rating control uses for its stars).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)env;
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiCalendarTarget *target = osui_calendar_target(handle);
      if (!target) return;
      target.enabled = (BOOL)enabled;
      for (NSButton *day in target.dayButtons) {
        [day setEnabled:(BOOL)enabled];
      }
      [target.prevButton setEnabled:(BOOL)enabled];
      [target.nextButton setEnabled:(BOOL)enabled];
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCalendarIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiCalendarTarget *target = osui_calendar_target(handle);
    if (target) e = target.enabled;
  });
  return (jboolean)e;
}

// Visibility and geometry apply to the container: it is the widget on screen,
// so hiding or moving it hides or moves the whole grid.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)thiz;
  NSView *container = (NSView *)(intptr_t)handle;
  if (!container) return;
  osui_on_main(^{
    [container setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCalendarIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSView *container = (NSView *)(intptr_t)handle;
  if (!container) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [container isHidden]; });
  return (jboolean)!hidden;
}

// Moves and resizes the container, then repositions the grid inside it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSView *container = (NSView *)(intptr_t)handle;
  if (!container) return;
  osui_on_main(^{
    @autoreleasepool {
      [container setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
      OsuiCalendarTarget *target = osui_calendar_target(handle);
      if (target) [target layoutSubviews];
    }
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSView *container = (NSView *)(intptr_t)handle;
  if (container) {
    osui_on_main(^{ frame = [container frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// The displayed month, written as {year, month} — both 1-based — into the
// supplied 2-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarGetDisplayedMonth(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 2) return;

  __block jint year = 0;
  __block jint month = 0;
  osui_on_main(^{
    OsuiCalendarTarget *target = osui_calendar_target(handle);
    if (target) {
      year = (jint)target.year;
      month = (jint)target.month;
    }
  });

  jint buf[2];
  buf[0] = year;
  buf[1] = month;
  (*env)->SetIntArrayRegion(env, out, 0, 2, buf);
}

// Moves the display one month back; reports nothing (the selection did not
// move).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarShowPreviousMonth(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiCalendarTarget *target = osui_calendar_target(handle);
      if (!target) return;
      [target showPreviousMonth];
    }
  });
}

// Moves the display one month forward; reports nothing.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarShowNextMonth(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiCalendarTarget *target = osui_calendar_target(handle);
      if (!target) return;
      [target showNextMonth];
    }
  });
}

// ---------------------------------------------------------------------------
// Calendar view: Scala date-change callback registration
// ---------------------------------------------------------------------------
// Shares the date picker's registration table (g_dates) and DateCallback
// contract: a calendar pick is a date change, so the same dispatch carries it.
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_dateCount; i++) {
    if (g_dates[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_dates[slot].callback) (*env)->DeleteGlobalRef(env, g_dates[slot].callback);
      if (g_dates[slot].cls)      (*env)->DeleteGlobalRef(env, g_dates[slot].cls);
      if (slot != g_dateCount - 1) g_dates[slot] = g_dates[g_dateCount - 1];
      memset(&g_dates[g_dateCount - 1], 0, sizeof(OsuiDateReg));
      g_dateCount--;
    }
  } else {
    if (slot < 0) {
      if (g_dateCount == g_dateCap) {
        int newCap = g_dateCap ? g_dateCap * 2 : 16;
        OsuiDateReg *grown = (OsuiDateReg *)realloc(g_dates,
            (size_t)newCap * sizeof(OsuiDateReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_dates   = grown;
        g_dateCap = newCap;
      }
      slot = g_dateCount++;
      memset(&g_dates[slot], 0, sizeof(OsuiDateReg));
    }
    if (g_dates[slot].callback) (*env)->DeleteGlobalRef(env, g_dates[slot].callback);
    if (g_dates[slot].cls)      (*env)->DeleteGlobalRef(env, g_dates[slot].cls);
    g_dates[slot].handle   = handle;
    g_dates[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_dates[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: pick `millis` as if the user clicked it.
//
// This moves the display to the instant's month (as a user would), then sends
// the day button's real action for that day — the same method AppKit sends
// when the user clicks a cell — so registration and dispatch are genuinely
// exercised. The whole path is synchronous, so the caller observes the event
// before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateCalendarSelect(JNIEnv *env,
    jobject thiz, jlong handle, jlong millis) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiCalendarTarget *target = osui_calendar_target(handle);
      if (!target) return;

      NSDate *date = osui_calendar_date(millis);
      NSDateComponents *comps = [target.calendar
          components:(NSCalendarUnitYear | NSCalendarUnitMonth) fromDate:date];
      if ((int)comps.year != target.year || (int)comps.month != target.month) {
        [target showMonth:(int)comps.year month:(int)comps.month];
      }

      NSInteger day = [target.calendar components:NSCalendarUnitDay fromDate:date].day;
      NSInteger cell = target.leadingBlanks + day - 1;
      if (cell < 0 || cell >= kCalendarCells) return;
      [target osuiDayAction:[target.dayButtons objectAtIndex:cell]];
    }
  });
}