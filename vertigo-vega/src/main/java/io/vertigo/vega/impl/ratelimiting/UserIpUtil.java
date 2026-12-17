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
package io.vertigo.vega.impl.ratelimiting;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

import io.vertigo.core.lang.Assertion;
import jakarta.servlet.http.HttpServletRequest;

/**
 * The IP address of the client of a request, as counted by the rate limitings of vega (the RateLimitingManager and the rate
 * limiting of the web services) : read from a header, an IPv6 address reduced to its /64 prefix.
 *
 * @author npiedeloup
 */
public final class UserIpUtil {
	private static final Set<String> USER_EXCLUDED_IPS = Set.of("127.0.0.1", "[0:0:0:0:0:0:0:1]"); //some IP can't be use as user IP

	private UserIpUtil() {
		//private constructor for util classes
	}

	/**
	 * Reads the address of the client in a header : the first address of the header, without the empty ones and the local ones.
	 *
	 * @param request the request
	 * @param headerName the name of the header (X-Forwarded-For, or a header set by a CDN like True-Client-Ip)
	 * @return the address of the client, empty if the header is not found or holds only empty or local addresses
	 */
	public static Optional<String> obtainUserIpFromHeader(final HttpServletRequest request, final String headerName) {
		Assertion.check()
				.isNotNull(request)
				.isNotNull(headerName);
		//-----
		final var ipEnumeration = request.getHeaders(headerName);
		if (ipEnumeration != null) {
			while (ipEnumeration.hasMoreElements()) {
				// a header line may be a proxy chain "client, proxy1, proxy2" (X-Forwarded-For) : the first address is the client one.
				// The reverse proxy in front of the application is responsible for the reliability of this header : the first proxy managed by the
				// application team overwrites it ; behind a CDN that appends to it, use useHeaderUserIp with the header set by the CDN.
				// TODO : a param for the proxies, read from the right : their number (the address that many from the right), or their
				// address ranges (the first address not in them, from right to left).
				for (final String headerUserIp : ipEnumeration.nextElement().split(",")) {
					final var trimmedHeaderUserIp = headerUserIp.trim();
					if (trimmedHeaderUserIp.isEmpty() || USER_EXCLUDED_IPS.contains(trimmedHeaderUserIp)) {
						continue;
					}
					return Optional.of(trimmedHeaderUserIp);
				}
			}
		}
		return Optional.empty();//header not found
	}

	/**
	 * An IPv6 address is counted by its /64 prefix : a client usually gets a whole /64 and may use any address in it.
	 * Any other key (IPv4 address, session id, invalid value) is returned as is. An IP literal is parsed, never resolved.
	 *
	 * @param userKey the user key
	 * @return the /64 prefix of an IPv6 address (ie: 2001:db8:1:2:0:0:0:0/64), else the user key
	 */
	public static String toIpv6Prefix(final String userKey) {
		Assertion.check().isNotNull(userKey);
		//-----
		final var address = IpWhitelistHelper.removeBracketsIpv6Address(userKey);
		if (address.indexOf(':') < 0 || !IpWhitelistHelper.IP_LITERAL_PATTERN.matcher(address).matches()) {
			return userKey;
		}
		try {
			final var inetAddress = InetAddress.getByName(address);
			if (!(inetAddress instanceof Inet6Address)) {
				return userKey; //an IPv4 mapped address (::ffff:1.2.3.4) is an IPv4 address
			}
			final byte[] prefix = inetAddress.getAddress();
			Arrays.fill(prefix, 8, prefix.length, (byte) 0);
			return InetAddress.getByAddress(prefix).getHostAddress() + "/64";
		} catch (final UnknownHostException e) {
			return userKey; //not a valid IP : counted as is
		}
	}
}
