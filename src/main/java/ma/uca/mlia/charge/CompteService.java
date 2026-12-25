package ma.uca.mlia.charge;

import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CompteService {

    private final CompteRepository repository;
    private final TransactionTemplate tx;
    private final AtomicInteger conflitsVersionnes = new AtomicInteger();
    private final AtomicInteger reessais = new AtomicInteger();

    public CompteService(CompteRepository repository, PlatformTransactionManager tm) {
        this.repository = repository;
        this.tx = new TransactionTemplate(tm);
    }

    public AtomicInteger conflitsVersionnes() { return conflitsVersionnes; }
    public AtomicInteger reessais() { return reessais; }

    @Transactional(readOnly = true)
    public double solde(Long id) {
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Compte inconnu")).getSolde();
    }

    /** Virement NON protege : le verrou optimiste remonte au client (409). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void virementNonBlinde(Long source, Long cible, double montant) {
        Compte s = repository.findById(source).orElseThrow();
        Compte c = repository.findById(cible).orElseThrow();
        s.debiter(montant);
        c.crediter(montant);
        repository.save(s);
        repository.save(c);
    }

    /**
     * Virement protege : un essai = une transaction NEUVE.
     *
     * Point cl' : capturer l'exception DANS la transaction qui a echoue la rend
     * "rollback-only" ; le commit suivant leve alors UnexpectedRollbackException.
     * En ouvrant une transaction par essai (TransactionTemplate), chaque echec
     * est isole et le reessai repart d'un etat sain.
     */
    public void virementBlinde(Long source, Long cible, double montant, int maxEssais) {
        for (int essai = 1; essai <= maxEssais; essai++) {
            try {
                tx.executeWithoutResult(status -> virementNonBlinde(source, cible, montant));
                return;
            } catch (ConcurrencyFailureException e) {
                conflitsVersionnes.incrementAndGet();
                reessais.incrementAndGet();
            }
        }
        throw new IllegalStateException("Virement impossible apres " + maxEssais + " essais");
    }
}