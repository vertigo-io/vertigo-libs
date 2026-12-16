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
package io.vertigo.datastore.plugins.filestore.s3;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.minio.GetObjectResponse;
import io.vertigo.core.lang.TempFile;
import io.vertigo.core.lang.WrappedException;
import okhttp3.Headers;

/**
 * Test of the local copy of a S3 object, without S3 server.
 */
public final class S3HelperTest {
	private static final int LARGE_OBJECT_SIZE = 200 * 1024;

	@Test
	public void testLargeObjectTempFileDeletedWhenClosed() throws IOException {
		final byte[] content = new byte[LARGE_OBJECT_SIZE];
		Arrays.fill(content, (byte) 'a');
		final long tempFilesCount = countTempFiles();
		//the same object read twice
		for (int i = 0; i < 2; i++) {
			//the temp file is not counted while the stream is open : on Linux, it is already unlinked from its directory
			try (final InputStream inputStream = S3Helper.toLocalInputStream(s3Object(new ByteArrayInputStream(content)))) {
				Assertions.assertArrayEquals(content, inputStream.readAllBytes());
			}
			Assertions.assertEquals(tempFilesCount, countTempFiles());
		}
	}

	@Test
	public void testLargeObjectTempFileDeletedWhenCopyFails() throws IOException {
		final long tempFilesCount = countTempFiles();
		final InputStream failingStream = new InputStream() {
			private int read;

			@Override
			public int read() throws IOException {
				if (read++ > 1024) {
					throw new IOException("connection reset");
				}
				return 'a';
			}
		};
		Assertions.assertThrows(WrappedException.class, () -> S3Helper.toLocalInputStream(s3Object(failingStream)));
		Assertions.assertEquals(tempFilesCount, countTempFiles());
	}

	private static GetObjectResponse s3Object(final InputStream body) {
		return new GetObjectResponse(Headers.of("Content-Length", String.valueOf(LARGE_OBJECT_SIZE)), "bucket", "region", "object", body);
	}

	private static long countTempFiles() throws IOException {
		try (final Stream<?> files = Files.list(TempFile.VERTIGO_TMP_DIR_PATH)
				.filter(path -> path.getFileName().toString().endsWith(".s3"))) {
			return files.count();
		}
	}
}
