# TP 27 — Test de charge et observabilité

**Cours :** Architecture Microservices — concurrence, verrouillage et mesure

**Objectif :** soumettre un service transactionnel à une **charge concurrente réelle**,
mesurer le taux d'échec et la latence, et démontrer l'effet **du verrou optimiste** et **du
retry** sur l'intégrité et le débit.

> Le lab (271) est protégé par connexion ; ce TP s'appuie sur son titre officiel :
> **« TP 27 : Test de charge & Observabilité : Concurrence + Verrou DB + Resilience4j +
> Actuator Metrics »**.

---

## Capture d'exécution

![Test de charge](screenshots/tp27-charge.png)

---

## 1. Le scénario

Deux comptes (100 000 chacun). On lance **200 virements concurrents** de 1 unité, en
faisant varier le nombre de threads.

```
POST /api/virement?source=1&cible=2&montant=1&mode=optimiste|direct
GET  /api/solde/{id}     GET /api/stats     GET /actuator/metrics
```

| Mode | Description |
|---|---|
| `direct` | aucune reprise : le verrou optimiste remonte en **HTTP 409** |
| `optimiste` | **5 essais**, chacun dans une transaction **neuve** |

## 2. Résultats mesurés

### Sans protection (`direct`, 32 threads)

```
2xx = 53    409 = 147    latence 330 ms   p95 1388 ms
```

**73 % des virements échouent.** C'est le comportement attendu d'un `@Version` sans
reprise sous forte contention.

### Avec retry (`optimiste`), montée en charge

| Threads | 2xx | 409 | latence moy. | p95 |
|---|---|---|---|---|
| 1 | **200** | 0 | 8,9 ms | 14 ms |
| 4 | 185 | 15 | 18,5 ms | 37 ms |
| 16 | 177 | 23 | 59,7 ms | 190 ms |
| 32 | 180 | **20** | 100,4 ms | 373 ms |

* **Séquentiel** : 100 % de succès, latence minimale.
* **Concurrent** : le retry ramène les échecs de **147 à ~20** (×7).
* La latence reste **sous 1 s** en moyenne ; le p95 augmente (files d'attente du pool).

### L'invariant, plus important que le débit

```
solde1 + solde2 = 200000.0   (avant ET après la charge, dans tous les modes)
```

Aucun virement n'est appliqué deux fois ni perdu : c'est **la** propriété à vérifier sur
un système transactionnel.

## 3. Le piège du retry transactionnel

Ma première implémentation capturait l'exception **dans** la transaction qui avait échoué :

```java
@Transactional
public void virementBlinde(...) {
    for (int i = 0; i < 5; i++) {
        try {
            virementNonBlinde(...);       // methode @Transactional
            return;
        } catch (ConcurrencyFailureException e) { /* reessai */ }
    }
}
```

Résultat : `UnexpectedRollbackException` au commit — la transaction était déjà marquée
**rollback-only**, le retry ne pouvait pas aboutir. Ce défaut est d'autant plus vicieux
que le **taux d'échec restait à ~53 %** sans message évident.

Correctif : une **transaction par essai** via `TransactionTemplate` :

```java
tx.executeWithoutResult(status -> virementNonBlinde(source, cible, montant));
```

Effet mesuré : taux de succès de 47 % → ~87 % à 32 threads.

## 4. Trois enseignements

1. **La charge révèle ce que les tests unitaires cachent.** Séquentiel : 200/200.
   32 threads : 53/200 sans reprise. Aucun test unitaire ne montre cela.
2. **Un retry n'est correct que s'il repart d'un état sain.** Un retry dans une
   transaction « empoisonnée » ne retente rien : il échoue plus tard, ailleurs.
3. **L'observabilité doit mesurer l'échec, pas seulement la disponibilité.** Le service
   répondait `200` (réponse dégradée) tout en échouant métier : sans le compteur de 409
   et de conflits, le problème resterait invisible.

## 5. Aller plus loin

| Amélioration | Effet attendu |
|---|---|
| verrou pessimiste `SELECT … FOR UPDATE` | zéro conflit, mais sérialisation des écritures |
| backoff exponentiel + jitter dans le retry | moins de collisions répétées |
| file d'attente (RabbitMQ, TP 31) | découple la charge du traitement |
| test de charge outillé (k6, Gatling) | montée en charge plus longue et reproductible |

Le générateur de charge fourni (`GenerateurCharge.java`) n'utilise que la JDK, sans outil
externe : il est suffisant pour comparer des comportements, pas pour certifier un débit
de production.