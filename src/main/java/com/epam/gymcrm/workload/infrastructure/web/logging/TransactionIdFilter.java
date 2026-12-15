package com.epam.gymcrm.workload.infrastructure.web.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gives every request a transaction id. A caller may send its own id in the X-Transaction-Id header,
 * so one operation has the same id in the logs of both sides; without the header a new id is generated.
 * The id is put into the logging context (key "transactionId"), so every log line of the request carries it,
 * and it is returned in the response header. Gym CRM's id comes with every Kafka record instead, as a header
 * that the workload listener reads with {@link #validOrNew}.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class TransactionIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Transaction-Id";
    public static final String MDC_KEY = "transactionId";

    /** Only short, plain ids are accepted, so a caller cannot put line breaks or junk into the log. */
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /**
     * The given transaction id if it is a short, plain id; otherwise (missing, too long, with spaces or line breaks)
     * a new random one. Used for the HTTP header here and for the message property in the workload listener.
     */
    public static String validOrNew(String transactionId) {
        if (transactionId == null || !VALID_ID.matcher(transactionId).matches()) {
            return UUID.randomUUID().toString();
        }
        return transactionId;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String transactionId = validOrNew(request.getHeader(HEADER));
        MDC.put(MDC_KEY, transactionId);
        response.setHeader(HEADER, transactionId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }
}
