/*
 * Copyright 2017 The Closure Compiler Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.google.javascript.jscomp;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.annotations.VisibleForTesting;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * An ordered set that moves values to the front when added (even if already contained) and which
 * allows for the marking of named points in time in the series from which point an accumulation of
 * all following values can be (efficiently) requested.
 */
final class Timeline<T> {

  private static class Event<T> {
    @Nullable Event<?> nextEvent;
    @Nullable Event<?> previousEvent;
    final T value;

    Event(T value) {
      checkNotNull(value);
      this.value = value;
    }
  }

  private static class Time {
    final String name;

    Time(String name) {
      checkNotNull(name);
      this.name = name;
    }

    @Override
    public boolean equals(Object anObject) {
      if (anObject instanceof Time time) {
        return name.equals(time.name);
      }
      return false;
    }

    @Override
    public int hashCode() {
      return name.hashCode();
    }
  }

  private final Map<Time, Event<Time>> eventsByTime = new LinkedHashMap<>();
  private final Map<T, Event<T>> eventsByValue = new LinkedHashMap<>();
  // The oldest end of the list. It is never removed, so every Event in the list has a
  // previousEvent. sentinel.nextEvent is the oldest Event, or null if the list is empty.
  private final Event<?> sentinel = new Event<>(new Time("-beginning-"));
  // In practice headEvent is Event<Time> or Event<T>
  private Event<?> headEvent = sentinel;

  void add(T value) {
    // No getSince() call can return values added before the first mark(), so don't keep them.
    if (eventsByTime.isEmpty()) {
      return;
    }
    addEvent(value, eventsByValue);
  }

  void remove(T value) {
    Event<T> event = eventsByValue.remove(value);

    // If the event already exists somewhere else in the history then...
    if (event != null) {
      unlink(event);
    }
  }

  void mark(String timeName) {
    addEvent(new Time(timeName), eventsByTime);
    pruneUnobservableValues();
  }

  /**
   * Removes the named marker. Until the next mark(timeName), getSince(timeName) returns null. Also
   * drops any values that no remaining marker can return.
   */
  void unmark(String timeName) {
    Event<Time> event = eventsByTime.remove(new Time(timeName));
    if (event == null) {
      return;
    }
    unlink(event);
    pruneUnobservableValues();
  }

  /** Unlinks the given event, which must currently be in the list. */
  private void unlink(Event<?> event) {
    // make the rest of the list not reference it...
    if (event.nextEvent != null) {
      event.nextEvent.previousEvent = event.previousEvent;
    } else {
      // if it was the head element then back the head reference up one node.
      headEvent = event.previousEvent;
    }
    event.previousEvent.nextEvent = event.nextEvent;

    // make it not reference the rest of the list.
    event.nextEvent = null;
    event.previousEvent = null;
  }

  /** Drops values older than the oldest marker. No getSince() call can return them. */
  private void pruneUnobservableValues() {
    while (sentinel.nextEvent != null && !(sentinel.nextEvent.value instanceof Time)) {
      Event<?> oldest = sentinel.nextEvent;
      eventsByValue.remove(oldest.value);
      unlink(oldest);
    }
  }

  /** Returns the number of value events currently retained. */
  @VisibleForTesting
  int getRetainedValueCount() {
    return eventsByValue.size();
  }

  @SuppressWarnings("unchecked")
  @Nullable List<T> getSince(String timeName) {
    List<T> values = new ArrayList<>();

    Event<?> firstEvent = eventsByTime.get(new Time(timeName));
    if (firstEvent == null) {
      return null;
    }

    for (Event<?> event = firstEvent; event != null; event = event.nextEvent) {
      // If the event contains a user provided value, accumulate it.
      if (!(event.value instanceof Time)) {
        values.add((T) event.value);
      }
    }

    return values;
  }

  // In practice V is either T or Time.
  private <V> void addEvent(V value, Map<V, Event<V>> eventsByKey) {
    Event<V> event = eventsByKey.get(value);

    // If the event already exists and is already at the front, do nothing.
    if (this.headEvent == event) {
      return;
    }

    // If the event already exists somewhere else in the history then...
    if (event != null) {
      // cut it out of the linked list...
      event.previousEvent.nextEvent = event.nextEvent;
      event.nextEvent.previousEvent = event.previousEvent;
      event.nextEvent = null;
    } else {
      // Otherwise create and track an event for the given value.
      event = new Event<V>(value);
      eventsByKey.put(value, event);
    }

    // Regardless, stick the event at the front.
    event.previousEvent = this.headEvent;
    this.headEvent.nextEvent = event;
    this.headEvent = event;
  }
}
