package ma.uca.mlia.charge;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.micrometer.core.instrument.MeterRegistry;

@RestController
@RequestMapping("/api")
public class ChargeController {

    private final CompteService service;
    private final MeterRegistry registry;
    private final AtomicLong virementsNotNull = new AtomicLong();

    public ChargeController(CompteService service, MeterRegistry registry) {
        this.service = service;
        this.registry = registry;
    }

    @GetMapping("/solde/{id}")
    public Map<String, Object> solde(@PathVariable Long id) {
        return Map.of("compte", id, "solde", service.solde(id));
    }

    /**
     * Virement a proteger. mode=optimiste -> reessai sous conflit (recommandé)
     *                    mode=direct   -> laisse remonter OptimisticLockException
     */
    @PostMapping("/virement")
    public Map<String, Object> virement(
            @RequestParam Long source,
            @RequestParam Long cible,
            @RequestParam double montant,
            @RequestParam(defaultValue = "optimiste") String mode) {
        long t0 = System.nanoTime();
        try {
            if ("direct".equalsIgnoreCase(mode)) {
                service.virementNonBlinde(source, cible, montant);
            } else {
                service.virementBlinde(source, cible, montant, 5);
            }
            virementsNotNull.incrementAndGet();
            return Map.of("statut", "OK", "dureeMs", (System.nanoTime() - t0) / 1_000_000);
        } catch (RuntimeException e) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.CONFLICT, "Conflit concurrent : " + e.getClass().getSimpleName());
        }
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return Map.of(
                "virementsReussis", virementsNotNull.get(),
                "conflitsVersionnes", service.conflitsVersionnes().get(),
                "reessaisEffectues", service.reessais().get(),
                "metriqueHttp", registry.get("http.server.requests").meters().size());
    }
}