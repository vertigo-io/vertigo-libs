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

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Implémentation de ServletInputStream qui fonctionne avec le CompressionServletRequestWrapper.
 * Il est suppos� qu'il est utilisé avec un flux compressé (Content-Encoding = gzip).
 * @author Emeric Vernat
 */
class CompressionRequestStream extends FilterServletInputStream {
	//the decompressed bytes are limited by the compression ratio, checked beyond 1 Mo (usual json : 5 to 20)
	private static final long RATIO_CHECKED_FROM_BYTES = 1024 * 1024L;
	private static final int MAX_RATIO = 250;
	//and by their size
	private static final long MAX_DECOMPRESSED_BYTES = 100 * 1024 * 1024L;
	private static final long SKIP_CHUNK_BYTES = 8192;

	private final HttpServletRequest request;
	private final CountingInputStream compressedStream;
	private long decompressedBytes;

	/**
	 * Construit un servlet input stream associé avec la request sp�cifi�e.
	 * @param request javax.servlet.http.HttpServletRequest
	 * @throws java.io.IOException   Erreur d'entrée/sortie
	 */
	CompressionRequestStream(final HttpServletRequest request) throws IOException {
		this(request, new CountingInputStream(request.getInputStream()));
	}

	private CompressionRequestStream(final HttpServletRequest request, final CountingInputStream compressedStream) throws IOException {
		super(new GZIPInputStream(compressedStream));
		this.request = request;
		this.compressedStream = compressedStream;
	}

	@Override
	public int read() throws IOException {
		final int result = super.read();
		checkRatio(result == -1 ? 0 : 1);
		return result;
	}

	@Override
	public int read(final byte[] bytes) throws IOException {
		return read(bytes, 0, bytes.length);
	}

	@Override
	public int read(final byte[] bytes, final int off, final int len) throws IOException {
		final int result = super.read(bytes, off, len);
		checkRatio(Math.max(result, 0));
		return result;
	}

	@Override
	public long skip(final long count) throws IOException {
		//skipped by chunks : the ratio is checked during the decompression
		long skipped = 0;
		while (skipped < count) {
			final long result = super.skip(Math.min(count - skipped, SKIP_CHUNK_BYTES));
			if (result <= 0) {
				break;
			}
			checkRatio(result);
			skipped += result;
		}
		return skipped;
	}

	private void checkRatio(final long readBytes) throws IOException {
		decompressedBytes += readBytes;
		if (decompressedBytes > RATIO_CHECKED_FROM_BYTES && decompressedBytes > MAX_RATIO * compressedStream.count) {
			throw new IOException("Compressed request refused : its compression ratio is too high");
		} else if (decompressedBytes > MAX_DECOMPRESSED_BYTES) {
			throw new IOException("Compressed request refused : too large once decompressed");
		}
	}

	/** Counts the compressed bytes read. */
	private static final class CountingInputStream extends FilterInputStream {
		private long count;

		CountingInputStream(final InputStream in) {
			super(in);
		}

		@Override
		public int read() throws IOException {
			final int result = super.read();
			count += result == -1 ? 0 : 1;
			return result;
		}

		@Override
		public int read(final byte[] bytes, final int off, final int len) throws IOException {
			final int result = super.read(bytes, off, len);
			count += Math.max(result, 0);
			return result;
		}

		@Override
		public long skip(final long n) throws IOException {
			final long result = super.skip(n);
			count += result;
			return result;
		}
	}

	/**
	 * Ferme cet input stream.
	 * @throws java.io.IOException   Erreur d'entrée/sortie
	 */
	@Override
	public void close() throws IOException {
		super.close();
		request.getInputStream().close();
	}

	/**
	 * Teste si cet input stream supporte les m�thodes <code>mark</code> et <code>reset</code>.
	 * @return boolean
	 * @see java.io.InputStream#mark(int)
	 * @see java.io.InputStream#reset()
	 */
	@Override
	public boolean markSupported() {
		return false; // Assume that mark is NO good for a gzipInputStream
	}
}
