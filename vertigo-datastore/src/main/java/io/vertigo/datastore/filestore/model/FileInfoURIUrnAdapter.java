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
package io.vertigo.datastore.filestore.model;

import io.vertigo.core.lang.BasicType;
import io.vertigo.core.lang.BasicTypeAdapter;

/**
 * Standard adapter of a file reference : a FileInfoURI is read and written as its urn (see FileInfoURI.toURN), for
 * instance to store it.
 * The file references exchanged with the pages are read and written as protected values by the FileInfoURIAdapter of
 * vertigo-ui.
 */
public final class FileInfoURIUrnAdapter implements BasicTypeAdapter<FileInfoURI, String> {

	@Override
	public FileInfoURI toJava(final String urn, final Class<FileInfoURI> type) {
		if (urn != null && !urn.isBlank()) {
			return FileInfoURI.fromURN(urn);
		}
		return null;
	}

	@Override
	public String toBasic(final FileInfoURI fileInfoURI) {
		if (fileInfoURI != null) {
			return fileInfoURI.toURN();
		}
		return null;
	}

	@Override
	public BasicType getBasicType() {
		return BasicType.String;
	}

}
