package ma.uca.mlia.charge;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Version;

/**
 * Compte bancaire avec VERROU OPTIMISTE (@Version).
 * Deux transactions concurrentes qui modifient la meme ligne : la seconde
 * echoue avec OptimisticLockException, elle doit etre rejouee.
 */
@Entity
public class Compte {

    @Id
    private Long id;
    private String titulaire;
    private double solde;

    @Version
    private long version;

    protected Compte() {
    }

    public Compte(Long id, String titulaire, double solde) {
        this.id = id;
        this.titulaire = titulaire;
        this.solde = solde;
    }

    public Long getId() { return id; }
    public String getTitulaire() { return titulaire; }
    public double getSolde() { return solde; }
    public long getVersion() { return version; }

    void debiter(double montant) {
        this.solde -= montant;
    }

    void crediter(double montant) {
        this.solde += montant;
    }
}