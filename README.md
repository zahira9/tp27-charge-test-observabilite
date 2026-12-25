# TP 27 — Test de charge et observabilité

Test de charge **réel** d'un service transactionnel : concurrence, verrou optimiste
(`@Version`), retry, et mesure des échecs via Actuator.

📄 **Rapport : [docs/RAPPORT-TP27.md](docs/RAPPORT-TP27.md)**

## Aperçu

![Test de charge](docs/screenshots/tp27-charge.png)

## Lancer

```powershell
mvn clean verify         # 2 tests de charge (génèrent ~1200 requêtes)
java -jar target/tp27-charge.jar
```

## Résultats clés (200 virements, 32 threads)

| Mode | Succès | Conflits (409) |
|---|---|---|
| `direct` (sans retry) | 53 | **147** |
| `optimiste` (retry ×5) | ~180 | ~20 |

**Invariant** : `solde1 + solde2 = 200000.0` avant et après la charge, dans tous les modes.

## Points clés

- générateur de charge en Java pur (`GenerateurCharge`), sans outil externe
- `@Version` JPA → `ObjectOptimisticLockingFailureException` sous concurrence
- **retry dans une transaction « rollback-only » ne fonctionne pas** : il faut une
  transaction par essai (`TransactionTemplate`)
- taux de succès : 47 % → ~87 % après correction
- mesurer les **409**, pas seulement la disponibilité : un service peut répondre 200 tout en échouant métier

## Validation

```
Tests run: 2, Failures: 0, Errors: 0  →  BUILD SUCCESS
```
```