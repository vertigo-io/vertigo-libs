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
package io.vertigo.vega.impl.servlet.filter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.util.Random;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;

/**
 * The decompression of a request body is limited by its ratio.
 */
public final class CompressionRequestStreamTest {

	@Test
	public void testUsualBodyIsRead() throws IOException {
		final byte[] usual = new byte[2 * 1024 * 1024];
		new Random(42).nextBytes(usual); //ratio about 1
		Assertions.assertEquals(usual.length, readAll(gzip(usual)));
		//under 1 Mo, the ratio is not checked
		Assertions.assertEquals(512 * 1024, readAll(gzip(new byte[512 * 1024])));
	}

	@Test
	public void testHighRatioRefused() throws IOException {
		final byte[] compressed = gzip(new byte[4 * 1024 * 1024]); //ratio about 1000
		Assertions.assertThrows(IOException.class, () -> readAll(compressed));
		//also when skipped
		Assertions.assertThrows(IOException.class, () -> {
			try (InputStream in = new CompressionRequestStream(requestOf(compressed))) {
				in.skip(Long.MAX_VALUE);
			}
		});
	}

	@Test
	public void testLargeDecompressedBodyRefused() throws IOException {
		//a ratio about 60 (under the max ratio), beyond 100 Mo once decompressed
		final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		final Random random = new Random(42);
		final byte[] chunk = new byte[64 * 1024];
		try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
			for (int i = 0; i < 1700; i++) {
				random.nextBytes(chunk);
				gzip.write(chunk, 0, 1024);
				gzip.write(new byte[chunk.length - 1024]);
			}
		}
		Assertions.assertThrows(IOException.class, () -> readAll(bytes.toByteArray()));
	}

	private static HttpServletRequest requestOf(final byte[] compressed) {
		return (HttpServletRequest) Proxy.newProxyInstance(CompressionRequestStreamTest.class.getClassLoader(), new Class[] { HttpServletRequest.class },
				new RequestBody(compressed));
	}

	private static int readAll(final byte[] compressed) throws IOException {
		final HttpServletRequest request = requestOf(compressed);
		try (InputStream in = new CompressionRequestStream(request)) {
			final byte[] buffer = new byte[8192];
			int total = 0;
			for (int read = in.read(buffer); read != -1; read = in.read(buffer)) {
				total += read;
			}
			return total;
		}
	}

	private static byte[] gzip(final byte[] data) throws IOException {
		final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
			gzip.write(data);
		}
		return bytes.toByteArray();
	}

	/** The body of a request : its input stream is created once. */
	private static final class RequestBody implements java.lang.reflect.InvocationHandler {
		private final ServletInputStream body;

		RequestBody(final byte[] content) {
			final ByteArrayInputStream in = new ByteArrayInputStream(content);
			body = new ServletInputStream() {
				@Override
				public int read() {
					return in.read();
				}

				@Override
				public int read(final byte[] b, final int off, final int len) {
					return in.read(b, off, len);
				}

				@Override
				public boolean isFinished() {
					return in.available() == 0;
				}

				@Override
				public boolean isReady() {
					return true;
				}

				@Override
				public void setReadListener(final ReadListener readListener) {
					//no async
				}
			};
		}

		@Override
		public Object invoke(final Object proxy, final java.lang.reflect.Method method, final Object[] args) {
			return "getInputStream".equals(method.getName()) ? body : null;
		}
	}
}
