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
package io.github.huber_and.docs.target;

import java.util.List;

import io.github.huber_and.docs.Configuration;
import io.github.huber_and.docs.Configuration.Mapper;
import io.github.huber_and.docs.Page;
import io.github.huber_and.docs.parser.Parser;
import io.github.huber_and.docs.transformer.LinkResolver;

/**
 * An output of the docs publisher: a wiki the parsed page tree is published to.
 *
 * Implementations are discovered through {@link java.util.ServiceLoader} — register
 * them in {@code META-INF/services/io.github.huber_and.docs.target.Target} — and
 * selected by {@link #name()} via {@code Configuration.output}. They need a
 * public no-argument constructor.
 *
 * The lifecycle per publish run is: {@link #init} once, after every mapper has been
 * parsed and the cross-space {@link LinkResolver} is known, then {@link #publish}
 * once per mapper.
 *
 * @author Andreas Huber
 */
public interface Target {

	/**
	 * The name this output is selected by, e.g. {@code confluence}.
	 *
	 * @return the name, lower case
	 */
	String name();

	/**
	 * Prepares the target for a publish run.
	 *
	 * @param config   the configuration, including the target-specific
	 *                 {@code Configuration.options}
	 * @param parser   the parser, to load the content of a page
	 * @param resolver the link index over the pages of all mappers
	 * @throws Exception if the target cannot be set up, e.g. due to an invalid option
	 */
	void init(Configuration config, Parser parser, LinkResolver resolver) throws Exception;

	/**
	 * Publishes the page tree of one mapper.
	 *
	 * @param mapper the mapper, naming the space and the optional root page
	 * @param pages  the parsed page tree of this mapper
	 * @throws Exception if publishing fails
	 */
	void publish(Mapper mapper, List<Page> pages) throws Exception;
}
