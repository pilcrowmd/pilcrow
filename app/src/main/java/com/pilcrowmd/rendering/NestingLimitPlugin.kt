// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import com.pilcrowmd.domain.markdown.NestingLimit
import io.noties.markwon.AbstractMarkwonPlugin
import org.commonmark.parser.Parser

/**
 * Registers [NestingLimit.postProcessor] on Markwon's parser (NEW-11). Its post-processor must be the
 * parser's FIRST: commonmark runs post-processors in registration order, and the task-list plugin's
 * post-processor walks the whole tree recursively inside `markwon.parse`. This is not the first plugin,
 * because Markwon's `RegistryImpl` always moves `CorePlugin` to the front; but `CorePlugin` adds no
 * post-processor, so passing this plugin to the builder first makes its post-processor the first.
 */
class NestingLimitPlugin : AbstractMarkwonPlugin() {

    override fun configureParser(builder: Parser.Builder) {
        builder.postProcessor(NestingLimit.postProcessor)
    }
}
