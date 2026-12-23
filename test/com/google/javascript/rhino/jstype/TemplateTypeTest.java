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
 *   John Lenz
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
import static com.google.javascript.rhino.testing.TypeSubject.assertType;

import com.google.javascript.rhino.jstype.NamedType.ResolutionKind;
import com.google.javascript.rhino.testing.BaseJSTypeTestCase;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Tests for the semantics of {@link TemplateType} */
@RunWith(JUnit4.class)
public final class TemplateTypeTest extends BaseJSTypeTestCase {

  @Test
  public void templateTypes_areNotEqual() {
    TemplateType t1 = new TemplateType(registry, "T");
    TemplateType t2 = new TemplateType(registry, "T");

    t1.resolve(registry.getErrorReporter());
    t2.resolve(registry.getErrorReporter());

    assertType(t1).isNotEqualTo(t2);
    assertType(t1).isSubtypeOf(t2);
  }

  @Test
  public void proxiesOf_templateTypes_areNotEqual() {
    TemplateType t1 = new TemplateType(registry, "T");
    TemplateType t2 = new TemplateType(registry, "T");

    NamedType t1Proxy =
        NamedType.builder(registry, "T")
            .setResolutionKind(ResolutionKind.NONE)
            .setReferencedType(t1)
            .build();
    NamedType t2Proxy =
        NamedType.builder(registry, "T")
            .setResolutionKind(ResolutionKind.NONE)
            .setReferencedType(t2)
            .build();

    assertType(t1Proxy).isNotEqualTo(t2Proxy);
    assertType(t1Proxy).isSubtypeOf(t2Proxy);
  }

  @Test
  public void templateTypes_areNotEqualToUnknown() {
    // Given
    TemplateType t = new TemplateType(registry, "T");
    assertThat(t.isUnknownType()).isTrue();

    // Then
    assertType(t).isNotEqualTo(UNKNOWN_TYPE);
    assertType(t).isNotEqualTo(CHECKED_UNKNOWN_TYPE);
  }

  @Test
  public void isTemplateType_unwrapsTemplatizedProxyAndNamedTypes() {
    TemplateType tpl = new TemplateType(registry, "T");
    TemplatizedType tmplTpl = createTemplatizedType(tpl);
    ProxyObjectType proxyTmpl = new ProxyObjectType(registry, tmplTpl);
    NamedType namedTmpl =
        NamedType.builder(registry, "NamedTmpl")
            .setResolutionKind(ResolutionKind.NONE)
            .setReferencedType(tmplTpl)
            .build();

    assertThat(tpl.isTemplateType()).isTrue();
    assertThat(tpl.toMaybeTemplateType()).isSameInstanceAs(tpl);
    assertThat(tmplTpl.isTemplateType()).isTrue();
    assertThat(tmplTpl.toMaybeTemplateType()).isSameInstanceAs(tpl);
    assertThat(proxyTmpl.isTemplateType()).isTrue();
    assertThat(proxyTmpl.toMaybeTemplateType()).isSameInstanceAs(tpl);
    assertThat(namedTmpl.isTemplateType()).isTrue();
    assertThat(namedTmpl.toMaybeTemplateType()).isSameInstanceAs(tpl);
  }

  @Test
  public void isTemplateType_returnsFalseForNonTemplateTypes() {
    TemplateType tpl = new TemplateType(registry, "T");
    NoResolvedType noResolved = new NoResolvedType(registry, "MissingT", null);
    NamedType namedNoResolved =
        NamedType.builder(registry, "MissingNamed")
            .setResolutionKind(ResolutionKind.NONE)
            .setReferencedType(noResolved)
            .build();
    TemplatizedType arrayOfNumber = createTemplatizedType(ARRAY_TYPE, NUMBER_TYPE);
    TemplatizedType arrayOfTpl = createTemplatizedType(ARRAY_TYPE, tpl);

    assertThat(noResolved.isTemplateType()).isFalse();
    assertThat(noResolved.toMaybeTemplateType()).isNull();
    assertThat(namedNoResolved.isTemplateType()).isFalse();
    assertThat(namedNoResolved.toMaybeTemplateType()).isNull();
    assertThat(arrayOfNumber.isTemplateType()).isFalse();
    assertThat(arrayOfNumber.toMaybeTemplateType()).isNull();
    assertThat(arrayOfTpl.isTemplateType()).isFalse();
    assertThat(arrayOfTpl.toMaybeTemplateType()).isNull();
    assertThat(ARRAY_TYPE.isTemplateType()).isFalse();
    assertThat(ARRAY_TYPE.toMaybeTemplateType()).isNull();
    assertThat(UNKNOWN_TYPE.isTemplateType()).isFalse();
    assertThat(UNKNOWN_TYPE.toMaybeTemplateType()).isNull();
  }
}
