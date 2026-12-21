/*
 * Copyright 2025-2026 Andreas Huber
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.huber_and.docs;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import io.github.huber_and.docs.parser.Parser;
import io.github.huber_and.docs.target.Target;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * Configuration of a publish run.
 *
 * Holds the connection to the target wiki (URL and credentials), the selected
 * input and output, the mappers from local content to wiki spaces, and
 * target-specific {@link #options}.
 *
 * @author Andreas Huber
 */
@Data
public class Configuration {

	/** Name of the input used when nothing else is configured. */
	public static final String DEFAULT_INPUT = "antora";

	/** Name of the output used when nothing else is configured. */
	public static final String DEFAULT_OUTPUT = "confluence";

	/** The base URL of the target wiki. */
	private String url;

	/**
	 * The username for authentication with the target wiki.
	 *
	 * Excluded from {@link #toString()} so that the account identifier — an e-mail
	 * address for Confluence Cloud — cannot end up in a build log. It still takes
	 * part in {@code equals}/{@code hashCode}.
	 */
	@ToString.Exclude
	private String username;

	/** The password or API token for authentication with the target wiki. */
	@ToString.Exclude
	@EqualsAndHashCode.Exclude
	private String password;

	/** Enable debug mode for dry-run operations without actual publishing. */
	private boolean debug;

	/** Set of mappers defining how local content maps to wiki spaces. */
	private Set<Mapper> mappers = new HashSet<>();

	/**
	 * Name of the {@link Parser} that reads the local content, as returned by
	 * {@link Parser#name()}; resolved through {@link java.util.ServiceLoader}.
	 * Ignored when {@link #parserClass} is set.
	 */
	private String input = DEFAULT_INPUT;

	/**
	 * Name of the {@link Target} the content is published to, as returned by
	 * {@link Target#name()}; resolved through {@link java.util.ServiceLoader}.
	 */
	private String output = DEFAULT_OUTPUT;

	/**
	 * Fully qualified name of a {@link Parser} implementation, for parsers that are
	 * not registered as a service. Takes precedence over {@link #input} when set.
	 *
	 * The class must implement {@link Parser} and provide a public no-argument
	 * constructor.
	 */
	private String parserClass;

	/**
	 * Input- and output-specific settings, for example {@code jira.url} for the
	 * Confluence output. Each input and output documents the keys it reads.
	 */
	private Map<String, String> options = new LinkedHashMap<>();

	/**
	 * Mapper configuration that defines how local content maps to a space of the
	 * target wiki.
	 *
	 * Maps a local directory structure to a specific space with an optional root
	 * page.
	 */
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	public static class Mapper {
		/** The space (Confluence space key, XWiki space, …) the content is published to. */
		private String space;

		/** The root page title under which content will be organized (optional). */
		private String root;

		/** The local file system path containing the content to publish. */
		private String path;

		/**
		 * Whether pages below {@link #root} that no longer exist locally are removed
		 * from the target (for Confluence: moved to the trash).
		 *
		 * When disabled, such pages are only reported in the build log, which makes it
		 * possible to preview the effect before enabling the deletion. Requires
		 * {@link #root} to be set — without a root page the scope would be the whole
		 * space.
		 */
		private boolean deleteOrphans = true;

		/**
		 * Former name of {@link #space}, kept so existing configurations keep
		 * working.
		 *
		 * @return the space
		 * @deprecated use {@link #space}
		 */
		@Deprecated(since = "0.4.0")
		public String getSpaceKey() {
			return space;
		}

		/**
		 * Former name of {@link #space}: accepts {@code <spaceKey>} in a
		 * Maven configuration and {@code spaceKey:} in a CLI configuration file.
		 *
		 * @param spaceKey the space
		 * @deprecated use {@link #space}
		 */
		@Deprecated(since = "0.4.0")
		public void setSpaceKey(final String spaceKey) {
			this.space = spaceKey;
		}
	}
}
