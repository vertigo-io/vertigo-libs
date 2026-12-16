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
package io.vertigo.account.authentication;

import java.io.Serializable;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.vertigo.account.impl.authentication.PasswordHelper;
import io.vertigo.account.impl.authentication.UsernamePasswordAuthenticationToken;
import io.vertigo.commons.codec.Codec;
import io.vertigo.commons.codec.CodecManager;
import io.vertigo.commons.codec.Encoder;
import io.vertigo.commons.impl.codec.CodecManagerImpl;
import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.config.ModuleConfig;
import io.vertigo.core.node.config.NodeConfig;

/**
 * Check of a password : the same computation for a known or an unknown login.
 * Each computed password is encoded once in base64 : the test counts these encodings.
 *
 * @author npiedeloup
 */
public final class UsernamePasswordAuthenticationTokenTest {

	private AutoCloseableNode node;
	private CountingCodecManager codecManager;

	@BeforeEach
	public void setUp() {
		node = new AutoCloseableNode(NodeConfig.builder()
				.addModule(ModuleConfig.builder("codec")
						.addComponent(CodecManager.class, CountingCodecManager.class)
						.build())
				.build());
		codecManager = (CountingCodecManager) node.getComponentSpace().resolve(CodecManager.class);
	}

	@AfterEach
	public void tearDown() {
		if (node != null) {
			node.close();
		}
	}

	@Test
	public void testPasswordCheckedForKnownAndUnknownLogin() {
		final UsernamePasswordAuthenticationToken trustedToken = new UsernamePasswordAuthenticationToken("admin", new PasswordHelper().createPassword("v3rt1g0"));
		//known login
		assertPasswordCheckedOnce(true, new UsernamePasswordAuthenticationToken("admin", "v3rt1g0"), trustedToken);
		assertPasswordCheckedOnce(false, new UsernamePasswordAuthenticationToken("admin", "otherPassword"), trustedToken);
		//unknown login : the authentication plugins check it against a default token of another login
		assertPasswordCheckedOnce(false, new UsernamePasswordAuthenticationToken("unknownLogin", "v3rt1g0"), trustedToken);
	}

	@Test
	public void testMalformedEncodedPassword() {
		final UsernamePasswordAuthenticationToken trustedToken = new UsernamePasswordAuthenticationToken("admin", "notAnEncodedPassword");
		assertPasswordCheckedOnce(false, new UsernamePasswordAuthenticationToken("admin", "notAnEncodedPassword"), trustedToken);
		assertPasswordCheckedOnce(false, new UsernamePasswordAuthenticationToken("unknownLogin", "notAnEncodedPassword"), trustedToken);
		Assertions.assertFalse(new PasswordHelper().checkPassword("short", "short"));
	}

	private void assertPasswordCheckedOnce(final boolean expectedMatch, final UsernamePasswordAuthenticationToken token, final UsernamePasswordAuthenticationToken trustedToken) {
		final int nbEncodingsBefore = codecManager.getBase64CodecCount();
		Assertions.assertEquals(expectedMatch, token.match(trustedToken));
		Assertions.assertEquals(1, codecManager.getBase64CodecCount() - nbEncodingsBefore, "The password must be computed once");
	}

	/**
	 * CodecManager counting the use of its base64 codec.
	 */
	public static final class CountingCodecManager implements CodecManager {
		private final CodecManager codecManager = new CodecManagerImpl();
		private final AtomicInteger base64CodecCount = new AtomicInteger();

		int getBase64CodecCount() {
			return base64CodecCount.get();
		}

		/** {@inheritDoc} */
		@Override
		public Codec<byte[], String> getBase64Codec() {
			base64CodecCount.incrementAndGet();
			return codecManager.getBase64Codec();
		}

		/** {@inheritDoc} */
		@Override
		public Codec<String, String> getHtmlCodec() {
			return codecManager.getHtmlCodec();
		}

		/** {@inheritDoc} */
		@Override
		public Encoder<String, String> getCsvEncoder() {
			return codecManager.getCsvEncoder();
		}

		/** {@inheritDoc} */
		@Override
		public Encoder<byte[], byte[]> getMD5Encoder() {
			return codecManager.getMD5Encoder();
		}

		/** {@inheritDoc} */
		@Override
		public Encoder<byte[], byte[]> getSha1Encoder() {
			return codecManager.getSha1Encoder();
		}

		/** {@inheritDoc} */
		@Override
		public Encoder<byte[], byte[]> getSha256Encoder() {
			return codecManager.getSha256Encoder();
		}

		/** {@inheritDoc} */
		@Override
		public Encoder<byte[], String> getHexEncoder() {
			return codecManager.getHexEncoder();
		}

		/** {@inheritDoc} */
		@Override
		public Codec<byte[], String> getBase64LegacyCodec() {
			return codecManager.getBase64LegacyCodec();
		}

		/** {@inheritDoc} */
		@Override
		public Codec<byte[], byte[]> getTripleDESCodec() {
			return codecManager.getTripleDESCodec();
		}

		/** {@inheritDoc} */
		@Override
		public Codec<byte[], byte[]> getAES128Codec() {
			return codecManager.getAES128Codec();
		}

		/** {@inheritDoc} */
		@Override
		public Codec<byte[], byte[]> getCompressionCodec() {
			return codecManager.getCompressionCodec();
		}

		/** {@inheritDoc} */
		@Override
		public Codec<Serializable, byte[]> getSerializationCodec() {
			return codecManager.getSerializationCodec();
		}

		/** {@inheritDoc} */
		@Override
		public Codec<Serializable, byte[]> getCompressedSerializationCodec() {
			return codecManager.getCompressedSerializationCodec();
		}
	}
}
