/*
 * vertigo - application development platform
 *
 * Copyright (C) 2013-2026, Vertigo.io, team@vertigo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.vertigo.account.authorization.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import io.vertigo.core.node.component.aspect.AspectAnnotation;

/**
 * This annotation must be inserted on methods and classes that need a secure check by AuthorizationName.
 * The annotation of a class is inherited by its subclasses.
 * The closest one applies, for a service as for a controller of vertigo-ui : on the method, else on the class of the
 * called service or controller (or its closest parent class), also for a method inherited from a parent class.
 * For a controller, the annotation of the method it overrides applies too.
 * For a service, an annotation on the interface of a component implemented by a class is not read, and a method overriding a @Secured method
 * keeps its check only if it is annotated or its class is.
 * @author npiedeloup
 */
@Target({ ElementType.METHOD, ElementType.TYPE })
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@AspectAnnotation
public @interface Secured {

	/**
	 * Returns the security configuration attributes (e.g. RoleUser, RoleAdmin).
	 *
	 * @return String The secure method attribute
	 */
	String[] value();
}
