package ma.uca.mlia.charge;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Générateur de charge minimaliste (pas d'outil externe requis).
 * Envoie {@code total} requêtes avec {@code concurrence} threads simultanés et
 * mesure latence moyenne, p95 et répartition des codes HTTP.
 */
public final class GenerateurCharge {

    public record Resultat(int concurrence, int total, double latenceMoyenneMs, double p95Ms,
                           long ok, long conflits, long erreurs, long dureeTotaleMs) {
        @Override
        public String toString() {
            return String.format(
                    "concurrence=%2d | duree=%5d ms | latence=%6.1f ms | p95=%6.1f ms | 2xx=%4d | 409=%4d | autres=%3d",
                    concurrence, dureeTotaleMs, latenceMoyenneMs, p95Ms, ok, conflits, erreurs);
        }
    }

    private GenerateurCharge() {
    }

    public static Resultat tirer(String urlTemplate, int total, int concurrence) throws Exception {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        ExecutorService pool = Executors.newFixedThreadPool(concurrence);
        CountDownLatch depart = new CountDownLatch(1);
        CountDownLatch fini = new CountDownLatch(total);
        List<Long> latences = Collections.synchronizedList(new ArrayList<>(total));
        long[] codes = new long[600];

        long t0 = System.nanoTime();
        for (int i = 0; i < total; i++) {
            pool.submit(() -> {
                try {
                    depart.await();
                    long s = System.nanoTime();
                    HttpRequest req = HttpRequest.newBuilder(URI.create(urlTemplate))
                            .timeout(Duration.ofSeconds(10))
                            .POST(HttpRequest.BodyPublishers.noBody())
                            .build();
                    HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                    latences.add((System.nanoTime() - s) / 1_000_000);
                    int code = resp.statusCode();
                    synchronized (codes) {
                        codes[Math.min(code, 599)]++;
                    }
                } catch (Exception e) {
                    synchronized (codes) {
                        codes[0]++;
                    }
                } finally {
                    fini.countDown();
                }
            });
        }
        depart.countDown();
        fini.await(60, TimeUnit.SECONDS);
        long duree = (System.nanoTime() - t0) / 1_000_000;
        pool.shutdownNow();

        List<Long> tri = new ArrayList<>(latences);
        Collections.sort(tri);
        double moyenne = tri.stream().mapToLong(Long::longValue).average().orElse(0);
        double p95 = tri.isEmpty() ? 0 : tri.get((int) Math.floor(tri.size() * 0.95)).doubleValue();

        long ok = 0, conflits = 0, autres = 0;
        synchronized (codes) {
            ok = codes[200] + codes[201] + codes[204];
            conflits = codes[409];
            autres = codes[0] + codes[500] + codes[503];
        }
        return new Resultat(concurrence, total, moyenne, p95, ok, conflits, autres, duree);
    }
}