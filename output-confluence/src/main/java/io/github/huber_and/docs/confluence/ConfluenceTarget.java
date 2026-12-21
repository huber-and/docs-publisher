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
package io.github.huber_and.docs.confluence;

import java.util.List;

import io.github.huber_and.docs.Configuration;
import io.github.huber_and.docs.Configuration.Mapper;
import io.github.huber_and.docs.Page;
import io.github.huber_and.docs.parser.Parser;
import io.github.huber_and.docs.target.Target;
import io.github.huber_and.docs.transformer.LinkResolver;

/**
 * Output that publishes the page tree to Confluence Cloud.
 *
 * Selected by the output name {@value #NAME}. Reads the Jira settings from the
 * options {@value JiraOptions#OPTION_URL}, {@value JiraOptions#OPTION_RENDERING}
 * and {@value JiraOptions#OPTION_DETECT_LINKS}; the mapper's space is the
 * Confluence space key.
 *
 * @author Andreas Huber
 */
public class ConfluenceTarget implements Target {

	/** The name this output is selected by. */
	public static final String NAME = "confluence";

	/** The client, created by {@link #init}. */
	private ConfluenceClient client;

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public void init(final Configuration config, final Parser parser, final LinkResolver resolver) {
		client = new ConfluenceClient(config, parser,
				new ConfluenceTransformer(resolver, JiraOptions.fromOptions(config.getOptions())));
	}

	@Override
	public void publish(final Mapper mapper, final List<Page> pages) throws Exception {
		if (client == null) {
			throw new IllegalStateException("init() must be called before publish()");
		}
		client.updatePages(mapper, pages);
	}
}
