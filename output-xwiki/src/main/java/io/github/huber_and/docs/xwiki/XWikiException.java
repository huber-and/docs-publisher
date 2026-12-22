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
package io.github.huber_and.docs.xwiki;

import java.io.IOException;

import lombok.Getter;

/**
 * Reports a request that XWiki answered with an unexpected status.
 *
 * @author Andreas Huber
 */
@Getter
public class XWikiException extends IOException {

	private static final long serialVersionUID = 1L;

	/** What XWiki answers when the page is locked: 412 Precondition Failed. */
	static final int LOCKED = 412;

	/** The HTTP status code of the response. */
	private final int status;

	/**
	 * Creates the exception.
	 *
	 * @param status  the HTTP status code of the response
	 * @param message what failed, without credentials
	 */
	public XWikiException(final int status, final String message) {
		super(message);
		this.status = status;
	}

	/**
	 * Tells whether the request failed because someone is editing the page.
	 *
	 * @return {@code true} if XWiki refused to write to a locked page
	 */
	public boolean isLocked() {
		return status == LOCKED;
	}
}
