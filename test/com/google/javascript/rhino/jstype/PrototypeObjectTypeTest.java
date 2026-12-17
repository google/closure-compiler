/*
 *
 * ***** BEGIN LICENSE BLOCK *****
 * Version: MPL 1.1/GPL 2.0
 *
 * The contents of this file are subject to the Mozilla Public License Version
 * 1.1 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 * http://www.mozilla.org/MPL/
 *
 * Software distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
 * for the specific language governing rights and limitations under the
 * License.
 *
 * The Original Code is Rhino code, released
 * May 6, 1999.
 *
 * The Initial Developer of the Original Code is
 * Netscape Communications Corporation.
 * Portions created by the Initial Developer are Copyright (C) 1997-1999
 * the Initial Developer. All Rights Reserved.
 *
 * Contributor(s):
 *   Nick Santos
 *
 * Alternatively, the contents of this file may be used under the terms of
 * the GNU General Public License Version 2 or later (the "GPL"), in which
 * case the provisions of the GPL are applicable instead of those above. If
 * you wish to allow use of your version of this file only under the terms of
 * the GPL and not to allow others to use your version of this file under the
 * MPL, indicate your decision by deleting the provisions above and replacing
 * them with the notice and other provisions required by the GPL. If you do
 * not delete the provisions above, a recipient may use your version of this
 * file under either the MPL or the GPL.
 *
 * ***** END LICENSE BLOCK ***** */

package com.google.javascript.rhino.jstype;

import static com.google.common.truth.Truth.assertThat;

import com.google.javascript.rhino.testing.BaseJSTypeTestCase;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class PrototypeObjectTypeTest extends BaseJSTypeTestCase {

  @Test
  public void testToString() {
    ObjectType type = registry.createAnonymousObjectType(null);
    assertThat(type.toString()).isEqualTo("{}");

    type.defineDeclaredProperty("foo", NUMBER_TYPE, null);
    assertThat(type.toString()).isEqualTo("{foo: number}");

    type.defineDeclaredProperty("bar", type, null);
    assertThat(type.toString())
        .isEqualTo(
            String.join(
                "\n",
                "{", //
                "  bar: {...},",
                "  foo: number",
                "}"));
  }

  @Test
  public void testDetectImplicitPrototypeCycle_doesNotLeakStateAfterCycle() {
    PrototypeObjectType proto = PrototypeObjectType.builder(registry).setName("Proto").build();
    PrototypeObjectType subProto =
        PrototypeObjectType.builder(registry)
            .setName("SubProto")
            .setImplicitPrototype(proto)
            .build();
    proto.setImplicitPrototype(proto);

    assertThat(proto.detectImplicitPrototypeCycle()).isTrue();
    assertThat(subProto.detectImplicitPrototypeCycle()).isTrue();

    // Breaking the cycle must not leave stale visited state on proto or subProto.
    proto.setImplicitPrototype(null);
    PrototypeObjectType child =
        PrototypeObjectType.builder(registry)
            .setName("Child")
            .setImplicitPrototype(subProto)
            .build();

    assertThat(child.detectImplicitPrototypeCycle()).isFalse();
    assertThat(subProto.detectImplicitPrototypeCycle()).isFalse();
    assertThat(proto.detectImplicitPrototypeCycle()).isFalse();
  }

  @Test
  public void testDetectImplicitPrototypeCycle_multiNodeAndLassoCycles() {
    PrototypeObjectType a = PrototypeObjectType.builder(registry).setName("A").build();
    PrototypeObjectType b =
        PrototypeObjectType.builder(registry).setName("B").setImplicitPrototype(a).build();
    PrototypeObjectType c =
        PrototypeObjectType.builder(registry).setName("C").setImplicitPrototype(b).build();
    PrototypeObjectType entry =
        PrototypeObjectType.builder(registry).setName("Entry").setImplicitPrototype(c).build();

    assertThat(entry.detectImplicitPrototypeCycle()).isFalse();

    // Form 3-node cycle a -> c -> b -> a with non-cycle entry -> c.
    a.setImplicitPrototype(c);
    assertThat(a.detectImplicitPrototypeCycle()).isTrue();
    assertThat(entry.detectImplicitPrototypeCycle()).isTrue();

    // Break the cycle and verify all nodes report acyclic again (checking entry first so an
    // earlier call on `a` cannot mask leaked visited state on `b`/`c`).
    a.setImplicitPrototype(null);
    assertThat(entry.detectImplicitPrototypeCycle()).isFalse();
    assertThat(c.detectImplicitPrototypeCycle()).isFalse();
    assertThat(b.detectImplicitPrototypeCycle()).isFalse();
    assertThat(a.detectImplicitPrototypeCycle()).isFalse();
  }
}
