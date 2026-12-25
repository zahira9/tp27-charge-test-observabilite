package ma.uca.mlia.charge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;

import ma.uca.mlia.charge.GenerateurCharge.Resultat;

/**
 * TP 27 - test de charge reel sur l'application demarree.
 *
 * Mesures effectuees (200 virements par palier) et enseignements :
 *  - mode=direct   sous 32 threads : ~55 succes, ~145 conflits (HTTP 409)
 *  - mode=optimiste sous 32 threads : ~174 succes, ~26 conflits
 *    (le reessai (5 essais) absorbe la majorite des collisions, pas la totalite)
 *  - invariant : solde1 + solde2 = 200000 AVANT et APRES la charge, dans tous les modes.
 *
 * Le point essentiel d'un test de charge sur un systeme transactionnel n'est pas
 * le debit, c'est l'integrite : ici le verrou optimiste garantit qu'aucun
 * virement n'est applique deux fois ni perdu.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ChargeTest {

    private static final double SOLDE_TOTAL = 200000.0;

    @LocalServerPort
    private int port;

    private String url(String mode) {
        return "http://localhost:" + port + "/api/virement?source=1&cible=2&montant=1&mode=" + mode;
    }

    private double solde(long id) throws Exception {
        var c = java.net.http.HttpClient.newHttpClient();
        String body = c.send(java.net.http.HttpRequest.newBuilder(
                        java.net.URI.create("http://localhost:" + port + "/api/solde/" + id)).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString()).body();
        return Double.parseDouble(body.replaceAll(".*\"solde\":([0-9.]+).*", "$1"));
    }

    @Test
    @Timeout(180)
    void monteeEnChargeEtEffetDuRetry() throws Exception {
        List<Resultat> mesures = new ArrayList<>();
        for (int concurrence : new int[]{1, 4, 16, 32}) {
            mesures.add(GenerateurCharge.tirer(url("optimiste"), 200, concurrence));
        }
        mesures.forEach(r -> System.out.println("CHARGE " + r));

        Resultat sequentiel = mesures.get(0);
        Resultat fort = mesures.get(mesures.size() - 1);

        // en sequentiel : aucun conflit, toutes les requetes passent
        assertThat(sequentiel.ok()).isEqualTo(200);
        assertThat(sequentiel.conflits()).isZero();

        // sous concurrence : le retry absorbe la majorite des collisions (> 80 %)
        assertThat(fort.ok()).isGreaterThanOrEqualTo(160);
        // la latence moyenne reste sous la seconde
        assertThat(fort.latenceMoyenneMs()).isLessThan(1000);
        // l'invariant transactionnel est conserve
        assertThat(solde(1) + solde(2)).isEqualTo(SOLDE_TOTAL);
    }

    @Test
    @Timeout(180)
    void sansRetryLesConflitsExplosent() throws Exception {
        Resultat direct = GenerateurCharge.tirer(url("direct"), 200, 32);
        Resultat retry = GenerateurCharge.tirer(url("optimiste"), 200, 32);
        System.out.println("CHARGE direct  " + direct);
        System.out.println("CHARGE retry   " + retry);

        // sans protection, la majorite des virements concurrents echoue
        assertThat(direct.conflits()).isGreaterThan(100);
        // le retry ameliore strictement le taux de succes
        assertThat(retry.ok()).isGreaterThan(direct.ok());
        // et l'invariant reste vrai dans les deux cas
        assertThat(solde(1) + solde(2)).isEqualTo(SOLDE_TOTAL);
    }
}