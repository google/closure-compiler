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

import static com.google.common.truth.Truth.assertThat;

import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Tests {@link Timeline}. */
@RunWith(JUnit4.class)
public class TimelineTest {

  private static class Event {
    final int hashcode;

    Event(int hashcode) {
      this.hashcode = hashcode;
    }

    @Override
    public int hashCode() {
      return hashcode;
    }

    @Override
    public boolean equals(Object obj) {
      if (obj instanceof Event event) {
        return event.hashcode == hashcode;
      }
      return false;
    }
  }

  private static final Event ATE_GREEN_EGGS = new Event(1);
  private static final Event ATE_HAM = new Event(2);
  private static final Event ATE_HASHBROWNS = new Event(3);
  private Timeline<Event> timeline;

  @Before
  public void setUp() throws Exception {
    timeline = new Timeline<>();
  }

  @Test
  public void testRemove_simple() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.remove(ATE_GREEN_EGGS);

    assertThat(timeline.getSince("Monday")).isEmpty();
  }

  @Test
  public void testRemove_maintainsOrder() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.add(ATE_HAM);
    timeline.add(ATE_HASHBROWNS);
    timeline.remove(ATE_HAM);

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_GREEN_EGGS, ATE_HASHBROWNS);
  }

  @Test
  public void testUnknownTimesReturnNull() {
    assertThat(timeline.getSince("Monday")).isNull();
  }

  @Test
  public void testDoesntReturnValuesBeforeTime() {
    timeline.add(ATE_GREEN_EGGS);
    timeline.mark("Monday");

    assertThat(timeline.getSince("Monday")).isEmpty();
  }

  @Test
  public void testReturnsValuesAfterTime() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_GREEN_EGGS);
  }

  @Test
  public void testMaintainsOrder1() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.add(ATE_HAM);

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_GREEN_EGGS, ATE_HAM).inOrder();
  }

  @Test
  public void testMaintainsOrder2() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.add(ATE_GREEN_EGGS);
    timeline.add(ATE_HAM);

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_GREEN_EGGS, ATE_HAM).inOrder();
  }

  @Test
  public void testMaintainsOrder3() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.add(ATE_HAM);
    timeline.add(ATE_GREEN_EGGS);

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_HAM, ATE_GREEN_EGGS).inOrder();
  }

  @Test
  public void testMaintainsOrder4() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.add(ATE_HAM);
    timeline.add(ATE_GREEN_EGGS);
    timeline.add(ATE_HAM);

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_GREEN_EGGS, ATE_HAM).inOrder();
  }

  @Test
  public void testUsesEqualityAndHashcode() {
    // Are object and hashcode equal.
    Event ateBerries = new Event(10);
    Event ateGrapes = new Event(10);

    timeline.mark("Monday");
    timeline.add(ateBerries);
    timeline.add(ateGrapes);

    assertThat(timeline.getSince("Monday")).containsExactly(ateBerries);
    assertThat(timeline.getSince("Monday")).containsExactly(ateGrapes);
  }

  @Test
  public void testUpdatesExistingTimes() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.mark("Monday");

    assertThat(timeline.getSince("Monday")).isEmpty();
  }

  @Test
  public void testManagesDifferentTimes() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.mark("Thursday");
    timeline.add(ATE_HAM);

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_GREEN_EGGS, ATE_HAM).inOrder();
    assertThat(timeline.getSince("Thursday")).containsExactly(ATE_HAM);
  }

  @Test
  public void testAddBeforeFirstMark_isNotRetained() {
    timeline.add(ATE_GREEN_EGGS);

    assertThat(timeline.getRetainedValueCount()).isEqualTo(0);
    timeline.mark("Monday");
    assertThat(timeline.getSince("Monday")).isEmpty();
  }

  @Test
  public void testMark_prunesValuesOlderThanOldestMark() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.add(ATE_HAM);

    // The only mark is now newer than both values, so both are pruned.
    timeline.mark("Monday");

    assertThat(timeline.getRetainedValueCount()).isEqualTo(0);
    assertThat(timeline.getSince("Monday")).isEmpty();
  }

  @Test
  public void testMark_keepsValuesNewerThanAnotherMark() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.mark("Thursday");
    timeline.add(ATE_HAM);

    // Thursday is now the oldest mark. Only values older than it are pruned.
    timeline.mark("Monday");

    assertThat(timeline.getRetainedValueCount()).isEqualTo(1);
    assertThat(timeline.getSince("Thursday")).containsExactly(ATE_HAM);
    assertThat(timeline.getSince("Monday")).isEmpty();
  }

  @Test
  public void testAddAfterPrune_isReturnedAgain() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.mark("Monday");

    timeline.add(ATE_GREEN_EGGS);

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_GREEN_EGGS);
  }

  @Test
  public void testRemoveAfterPrune_isNoOp() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.mark("Monday");
    timeline.add(ATE_HAM);

    timeline.remove(ATE_GREEN_EGGS);

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_HAM);
  }

  @Test
  public void testUnmark_getSinceReturnsNull() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);

    timeline.unmark("Monday");

    assertThat(timeline.getSince("Monday")).isNull();
  }

  @Test
  public void testUnmark_unknownTime_isNoOp() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);

    timeline.unmark("Tuesday");

    assertThat(timeline.getSince("Monday")).containsExactly(ATE_GREEN_EGGS);
  }

  @Test
  public void testUnmark_oldestTime_prunesValuesOnlyItCouldObserve() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.mark("Tuesday");
    timeline.add(ATE_HAM);

    timeline.unmark("Monday");

    assertThat(timeline.getRetainedValueCount()).isEqualTo(1);
    assertThat(timeline.getSince("Tuesday")).containsExactly(ATE_HAM);
  }

  @Test
  public void testUnmark_newestTime_keepsOlderValues() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);
    timeline.mark("Tuesday");

    timeline.unmark("Tuesday");
    timeline.add(ATE_HAM);

    assertThat(timeline.getRetainedValueCount()).isEqualTo(2);
    assertThat(timeline.getSince("Monday")).containsExactly(ATE_GREEN_EGGS, ATE_HAM).inOrder();
  }

  @Test
  public void testUnmark_lastTime_dropsAllValues() {
    timeline.mark("Monday");
    timeline.add(ATE_GREEN_EGGS);

    timeline.unmark("Monday");
    timeline.add(ATE_HAM);

    assertThat(timeline.getRetainedValueCount()).isEqualTo(0);
    timeline.mark("Monday");
    timeline.add(ATE_HASHBROWNS);
    assertThat(timeline.getSince("Monday")).containsExactly(ATE_HASHBROWNS);
  }

  @Test
  public void testChangeTrackerDeletedFunctionRemovedFromTimeline() {
    ChangeTracker changeTracker = new ChangeTracker();
    Node function = IR.function(IR.name("foo"), IR.paramList(), IR.block());
    IR.root(IR.script(function));

    // Establish baseline
    var unused = changeTracker.getChangedScopeNodesForPass("PassName");

    changeTracker.reportChangeToChangeScope(function);
    function.detach();
    changeTracker.reportFunctionDeleted(function);

    // This should be ignored because the function is marked as deleted.
    changeTracker.reportChangeToChangeScope(function);

    assertThat(changeTracker.getChangedScopeNodesForPass("PassName")).isEmpty();
  }
}
