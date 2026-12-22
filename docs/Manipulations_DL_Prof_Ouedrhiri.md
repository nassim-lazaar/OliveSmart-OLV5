# OliveSmart (OLV-5) — Manipulations Deep Learning & Données Maroc

**Volet encadré par Prof. Ouedrhiri**  
**Livrable** : Master Notebook autonome Google Colab Pro (`OliveSmart_OLV5_ColabPro_Manipulations.ipynb`) + vérification locale 100 % sur données réelles (`verify_m1_m8_real.py`).

![Synthèse M1–M7 sur données réelles](fig_drought_morocco_m1_m7.png)

---

## 1. Données 100 % RÉELLES & Contrôles d'intégrité

- **FAOSTAT QCL** : 2 131 lignes rendements (`kg/ha`), 45 pays (`1961–2024`), avec drapeaux qualité (`A`, `E`, `X`), production et surfaces récoltées (`faostat_prod_area.csv`).
- **Correction Unicode majeure** : `Türkiye` (FAOSTAT) → `Turkiye` (NASA POWER), évitant l'exclusion silencieuse de la Turquie lors des jointures climatiques (**Test `n = 161`** au lieu de `159`).
- **NASA POWER 45 pays** : 23 760 lignes mensuelles (`1981–2024`), tous les pays vérifient `std inter-annuelle > 0`.
- **Nouvelle base Maroc 6 bassins oléicoles** (`olive_results/nasa_power_morocco_6basins_real.csv`) : **3 240 lignes** (`6 bassins × 45 ans × 12 mois`, **`1981–2025`**), mois récapitulatif `13` et sentinelles `-999` nettoyés, **0 valeur manquante sur 2021–2024**, **zéro climat synthétique**.

| Bassin oléicole Maroc | Lat, Lon | Poids | `std(T2M)` | `std(PRECTOTCORR)` | `std(RH2M)` | `std(SW_DWN)` |
|---|---:|---:|---:|---:|---:|---:|
| Fès-Meknès | `(33.89, -5.55)` | `0,26` | 0,763 | 0,540 | 3,197 | 0,528 |
| Marrakech-Safi | `(31.63, -8.01)` | `0,22` | 0,744 | 0,269 | 3,350 | 0,610 |
| Béni Mellal-Khénifra | `(32.34, -6.35)` | `0,17` | 0,838 | 0,475 | 3,882 | 0,553 |
| Tanger-Tétouan-Al Hoceïma | `(35.17, -5.27)` | `0,15` | 0,729 | 0,690 | 2,569 | 0,534 |
| Oriental | `(34.92, -2.32)` | `0,11` | 0,668 | 0,287 | 2,262 | 0,577 |
| Souss-Massa | `(30.43, -9.60)` | `0,09` | 0,621 | 0,321 | 3,099 | 0,458 |

---

## 2. Réconciliation du protocole officiel unifié

| Split | Ancien README (`OLV-5` gelé) | **Nouveau protocole unifié (M1–M8)** | Taille (climat réel `1982–2024`) |
|---|---|---|---|
| **Train** | `1967–2016` | `≤ 2016` (climat réel dès `1982`) | `n = 1 205` |
| **Validation** | `2017–2019` | **`2017–2018`** | `n = 81` |
| **Calibration conforme** | `2020` (`n = 40` seul) | **`2019–2020`** (2 campagnes complètes) | `n = 80` |
| **Test** | `2021–2024` | `2021–2024` (sécheresse Maroc `2023–2024`) | `n = 161` |

Validation glissante complémentaire : **`B1`** (`2017–2018`), **`B2`** (`2019–2020`), **`B3`** (`2021–2022`), **`B4`** (`2023–2024`).

---

## 3. Synthèse des 8 manipulations (résultats locaux vérifiés, `seed = 42`)

> ⚠️ Les métriques ci-dessous proviennent de l'exécution locale réelle sur CPU (`verify_m1_m8_real.py`, 1 graine, époques bornées). Le run complet **Optuna TPE (30 essais égalisés) × 5 graines (`42..46`) + CatBoost/XGBoost GPU + SHAP** est prêt dans le Master Notebook Colab Pro A100.

### M1 — Spatialisation 6 bassins Maroc & sensibilité qualité (`Flag A`, `<500 ha`)
- **Objectif** : remplacer le point unique `Fès-Meknès` par une moyenne pondérée des 6 bassins marocains et mesurer l'impact des drapeaux `A` et des pays micro-surfaces (`< 500 ha` : Koweït 5 ha, Malte 12,5 ha, Brésil 40 ha, Bosnie 110 ha, Ouzbékistan 138 ha, Taïwan 199 ha, Chine 297,5 ha).
- **Résultats Ridge M1** :
  - `1 point` : Test MAE = **547,4 kg/ha** (Val `863,9`) | Maroc `2023–2024` = **761,3 kg/ha**
  - `6 bassins` : Test MAE = **547,4 kg/ha** (Val `863,7`) | Maroc `2023–2024` = **773,4 kg/ha**
  - `Sans micro-surfaces (≥ 500 ha, n=135)` : **Val MAE chute de 863,7 → 673,6 kg/ha** (`RMSE` test `1 010,5 → 987,0`) — confirme que les micro-surfaces gonflent fortement la variance de validation !
  - `Flag A uniquement (n=91)` : Test MAE = **749,8 kg/ha** (séries officielles non lissées, plus difficiles que les estimations `E` régulières).

### M2 — Variables agronomiques de stress hydrique & thermique
- **Variables strictement causales (fit sur `Train ≤ 2016`)** : **SPI-3/6/12** (McKee Gamma CDF → PPF Normale), **GDD** (base 10 °C, plafond 35 °C), stress thermique floraison (`T2M` avril–mai), **VPD** (Tetens), froid hivernal (`chilling_proxy` déc–fév), **`alternance × SPI-6`**, anomalies glissantes 5 ans (`P_z5`, `T_z5`, `VPD_z5`).
- **Résultats Ridge (6 bassins)** :
  - `Hist_only` : Test MAE **535,5** | `R² = 0,884` | Maroc `2023–2024` **681,4 kg/ha**
  - `Hist + M1 météo simple` : Test MAE **547,4** | `R² = 0,881` | Maroc `2023–2024` **773,4 kg/ha**
  - **`Hist + M2 agro uniquement`** : Test MAE **547,9** | **`R² = 0,886`** | **Maroc `2023–2024` = 588,5 kg/ha (−184,9 kg/ha !)**
  - `Hist + M1 + M2` : Test MAE **550,6** | **`R² = 0,888`** (meilleur `RMSE = 980,9 kg/ha`, meilleur Val `854,0`) | Maroc `2023–2024` **669,6 kg/ha**

### M3 — 5 transformations de la cible (Ridge, évaluées en `kg/ha`)
| Transformation | Val MAE (`2017–2018`) | Test MAE (`2021–2024`) | Maroc `2023–2024` MAE | Constat |
|---|---:|---:|---:|---|
| `raw` ($y$) | 854,0 | **550,6** | 669,6 | Référence linéaire stable |
| `ratio_mu5` ($y/\mu_5$) | 849,5 | 614,9 | 712,6 | Léger gain Val, sensible aux petites $\mu_5$ |
| `log1p` ($\log(1+y)$) | 1 054,4 | 1 767,1 | 519,2 | Extrapolation exponentielle `expm1` sur outliers |
| **`delta_lag2` ($y - y_{t-2}$)** | **773,3** | 578,7 | 634,5 | **Meilleure cible sur Validation (−80,7 kg/ha)** |
| `country_z` ($(y-\mu_c)/\sigma_c$) | 1 046,4 | 1 191,5 | 377,9 | Biais négatif fort sur pays à dérive |

→ **`delta_lag2` est sélectionnée strictement sur Validation** pour les modèles Deep Learning M4/M5 (aucun *test peeking*).

### M4 & M5 — 4 architectures DL & 5 fonctions de perte
| Modèle (M4 / M5) | Val MAE | Test MAE | `R²` | Maroc `2023–2024` MAE |
|---|---:|---:|---:|---:|
| Persistance (`lag2`) | — | 635,9 | 0,805 | 677,8 |
| `Baseline MLP` (M1, `raw`, MSE) | 870,1 | 601,7 | 0,863 | 580,8 |
| `ResMLP` (M2, `delta_lag2`, MSE) | 795,9 | 574,4 | 0,842 | 508,4 |
| `ResMLP` (M2, `delta_lag2`, MAE) | 773,7 | 572,2 | 0,856 | 482,6 |
| `ResMLP` (M2, `delta_lag2`, Huber) | 790,5 | 580,7 | 0,856 | 678,5 |
| **`ResMLP` (M2, `delta_lag2`, Pinball)** | **750,1** | **564,6** | **0,865** | 588,0 |
| `ResMLP` (M2, `delta_lag2`, **Drought-Asym L1**) | 788,9 | 615,2 | 0,859 | **465,0** |
| **`Attn-BiGRU` (12m réel + lags + emb, Pinball)** | **739,0** | **563,3** | **0,869** | 636,8 |
| **`Attn-BiGRU` (12m réel + lags + emb, Drought-Asym L1)** | 776,0 | 621,8 | 0,856 | **408,3** |

*(`1D-TCN` causal dilaté est également implémenté et exécuté dans le Master Notebook Colab Pro A100.)*

**Enseignement clé pour la soutenance** :
- Sur la précision **globale** (`2021–2024`), **`Attn-BiGRU` Pinball** (`563,3 kg/ha`, Val **`739,0`**) et **`ResMLP` Pinball** (`564,6`, Val **`750,1`**) réduisent l'erreur de **−37 à −38 kg/ha** en Test (et **−120 à −131 kg/ha** en Val !) face au `Baseline MLP`.
- Sur la **sécheresse sévère Maroc `2023–2024`** (`y = 851,7` et `871,7 kg/ha`), la perte **`Drought-Asymmetric L1`** coupe l'erreur de **773,4 → 408,3 kg/ha (−47 %)** avec `Attn-BiGRU` (et **465,0 kg/ha** avec `ResMLP`), en acceptant un léger compromis de biais global (`−106` à `−239 kg/ha`).

### M6 — Optimiseurs, Schedulers, Optuna TPE (30 essais × 5 graines) & Rolling `B1–B4`
- Implémenté intégralement dans le notebook Colab Pro (`Adam`/`AdamW`/`SGD+Momentum`, `Constant`/`CosineAnnealingLR`/`ReduceLROnPlateau`, **30 essais Optuna TPE égalisés × 5 graines `42..46`** sur **XGBoost CUDA**, **CatBoost GPU**, **ResMLP**, **Attn-BiGRU**, **1D-TCN**).
- Vérification glissante locale `B1–B4` (Ridge M1 vs M2+M3 `delta_lag2`) :
  - `B1 (2017–2018)` : `863,9 → 769,4 kg/ha` (**−94,5 kg/ha**)
  - `B4 (2023–2024)` : Pers. `635,2` | M1 `610,5` → **M2+M3 `599,1 kg/ha`**

### M7 — Calibration conforme à 90 % (`Cal = 2019–2020`, `Test = 2021–2024`)
| Méthode (`ResMLP Pinball`) | PICP global (cible 90 %) | MPIW global (kg/ha) | Maroc `2023–2024` PICP | Bornes Maroc `2023` / `2024` (`y = 852 / 872`) |
|---|---:|---:|---:|---|
| `Split_Abs` | 86,3 % | 2 309 | 100 % | `[205 ; 2 568]` / `[331 ; 2 694]` |
| `Split_Rel` | 88,8 % | 3 042 | 100 % | `[768 ; 2 006]` / `[837 ; 2 188]` |
| `Vol_Norm` | 86,3 % | 3 003 | 0 % | `[911 ; 1 862]` / `[1 071 ; 1 954]` |
| **`True_CQR` (multi-têtes `q05/q95`)** | **89,4 %** | **2 417** | **100 %** | **`[633 ; 1 945]` / `[763 ; 2 179]`** |
| `ACI_VolNorm` ($\gamma = 0,05$) | 87,6 % | 3 298 | 50 % | `[812 ; 1 962]` / `[1 016 ; 2 009]` |

→ **`True_CQR`** atteint quasi exactement la cible nominale (**89,4 %** vs `80,5 %` CatBoost historique) avec une largeur serrée (`2 417 kg/ha` global, `1 323 kg/ha` au Maroc) et **100 % de couverture sur la sécheresse `2023–2024`** ! À l'inverse, `Vol_Norm` échoue sur le Maroc (`0 %`) car la volatilité historique pré-sécheresse du Maroc était artificiellement faible.

### M8 — Explicabilité (`SHAP`), Biais par sous-groupe, Bootstrap cluster-pays & Track B
- **Bootstrap cluster-pays (`2 000` tirages, `42` clusters, graine unique `42`)** :
  - `ResMLP Pinball` vs `Baseline MLP` : `ΔMAE = −37,04 kg/ha`, IC 95 % `[−100,05 ; +30,61]`, `p = 0,266` (tendance favorable, puissance limitée par 1 graine → à confirmer sur 5 graines A100).
  - `Attn-BiGRU Pinball` vs `Baseline MLP` : `ΔMAE = −38,38 kg/ha`, IC 95 % `[−110,29 ; +37,88]`, `p = 0,316`.
- **Régions (Test MAE `ResMLP` / `Attn-BiGRU`)** : Maghreb **`235,7 / 219,0`**, Europe du Sud `399,8 / 400,0`, Amériques/Autres `663,8 / 650,9`, Moyen-Orient `737,3 / 749,0`.
- **Régime de sécheresse `SPI-6`** : le biais de `ResMLP Pinball` est positif en sécheresse sévère (`+144,0 kg/ha`), ce qui justifie pleinement l'étude de la perte asymétrique **`Drought-Asymmetric L1`** !
- **Track B** (dans le notebook Colab Pro) : **explicitement étiqueté *semi-synthétique***, stress-test parcellaire marocain ré-ancré sur la **météo réelle 6 bassins NASA POWER (`2017–2024`)** et l'échelle FAOSTAT Maroc hors sécheresse (`~1 584 kg/ha`).

---

## 4. Comment exécuter le Master Notebook sur Google Colab Pro (A100 GPU)

1. Importer **`OliveSmart-OLV5/notebooks/OliveSmart_OLV5_ColabPro_Manipulations.ipynb`** dans Google Colab Pro (une copie identique est dans `OliveSmart_OLV5/`).
2. Menu **Exécution → Modifier le type d'exécution → GPU A100** (L4 ou T4 fonctionnent aussi grâce à l'auto-détection TF32 / `bfloat16` AMP / XGBoost CUDA / CatBoost GPU).
3. *(Optionnel, plus rapide)* Uploader `OliveSmart_OLV5/olive_results/` (contenant les 3 CSV cachés) dans le répertoire courant Colab pour sauter les téléchargements réseau.
4. Laisser **`QUICK_MODE = False`** (configuration par défaut pour le run complet `30 essais Optuna TPE × 5 graines 42..46`), puis **Exécution → Tout exécuter** (~10–20 min sur A100).
5. Récupérer l'archive **`olive_results_manipulations.zip`** téléchargée automatiquement (tous les CSV, JSON, et figures `fig_m1_...` à `fig_m8_...` haute résolution pour la présentation).
