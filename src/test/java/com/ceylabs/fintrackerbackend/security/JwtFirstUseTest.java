package com.ceylabs.fintrackerbackend.security;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * JJWT looks up its JSON writer the first time it creates a token. Before 0.12.4, a second token requested
 * while that was still going on failed, so signing in just after a restart could give an error.
 */
class JwtFirstUseTest {

    private static final int ROUNDS = 5;
    private static final int THREADS = 16;
    private static final int MILLIS_BETWEEN_THREADS = 3;

    @Test
    void tokensCanBeCreatedWhileTheFirstOneIsStillBeingCreated() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            createTokensWithUnusedLibrary();
        }
    }

    /** A new class loader gets its own copy of the library, which has not looked anything up yet. */
    private void createTokensWithUnusedLibrary() throws Exception {
        try (URLClassLoader unused = new URLClassLoader(classpath(), ClassLoader.getPlatformClassLoader());
             ExecutorService threads = Executors.newFixedThreadPool(THREADS)) {
            Class<?> creator = unused.loadClass(TokenCreator.class.getName());
            CyclicBarrier ready = new CyclicBarrier(THREADS);
            List<Future<Object>> tokens = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                // Not all at once: the failure needs a thread to arrive while another is part way through
                Callable<?> createToken = (Callable<?>) creator.getConstructor(CyclicBarrier.class, long.class)
                        .newInstance(ready, (long) i * MILLIS_BETWEEN_THREADS);
                tokens.add(threads.submit(() -> {
                    Thread.currentThread().setContextClassLoader(unused);
                    return createToken.call();
                }));
            }
            for (Future<Object> token : tokens) {
                token.get(); // throws if creating it failed
            }
        }
    }

    private static URL[] classpath() throws Exception {
        List<URL> urls = new ArrayList<>();
        for (String path : System.getProperty("java.class.path").split(File.pathSeparator)) {
            urls.add(new File(path).toURI().toURL());
        }
        return urls.toArray(URL[]::new);
    }

    public static class TokenCreator implements Callable<String> {

        private final CyclicBarrier ready;
        private final long delayMillis;

        public TokenCreator(CyclicBarrier ready, long delayMillis) {
            this.ready = ready;
            this.delayMillis = delayMillis;
        }

        @Override
        public String call() throws Exception {
            JwtBuilder token = Jwts.builder().subject("user@example.com").signWith(Keys.hmacShaKeyFor(new byte[32]));
            ready.await();
            Thread.sleep(delayMillis);
            return token.compact();
        }
    }
}
