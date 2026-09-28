package com.knoden.pim.workspaces;

import org.apache.commons.logging.Log;
import org.slf4j.helpers.FormattingTuple;
import org.slf4j.helpers.MessageFormatter;

/**
 * The loader's logging. {@link WorkspaceClasspathEnvironmentPostProcessor} runs before Spring
 * Boot's logging system starts, and lines logged the ordinary way then are lost (seen live: the
 * refusal of an untrusted pimi reached neither the console nor the log file). So the loader logs to
 * a {@code DeferredLogFactory} log, which holds its lines and writes them once logging is up.
 * Messages use SLF4J's {@code {}} placeholders; a trailing {@link Throwable} is logged as the cause.
 */
final class PimiLog {

    private final Log log;

    PimiLog(Log log) {
        this.log = log;
    }

    void debug(String format, Object... arguments) {
        if (log.isDebugEnabled()) {
            FormattingTuple message = MessageFormatter.arrayFormat(format, arguments);
            log.debug(message.getMessage(), message.getThrowable());
        }
    }

    void info(String format, Object... arguments) {
        if (log.isInfoEnabled()) {
            FormattingTuple message = MessageFormatter.arrayFormat(format, arguments);
            log.info(message.getMessage(), message.getThrowable());
        }
    }

    void warn(String format, Object... arguments) {
        if (log.isWarnEnabled()) {
            FormattingTuple message = MessageFormatter.arrayFormat(format, arguments);
            log.warn(message.getMessage(), message.getThrowable());
        }
    }
}
