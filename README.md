# WebApp Manager 0.5.0

Gestionnaire Android local de sites web, avec sélection du navigateur installé pour chaque site et création de raccourcis individuels sur l'écran d'accueil.

## Pourquoi cette appli

Chrome, Brave et Cromite décident eux-mêmes quels sites peuvent être « installés »
comme une appli. Certains, comme LinkedIn, sont refusés, et l'appli installée
reste liée au navigateur qui l'a créée. WebApp Manager rend ce choix à
l'utilisateur : **n'importe quel site HTTPS** peut avoir son icône et sa fenêtre,
et on choisit **le navigateur site par site**.

## Comment ça marche

1. Tu ajoutes une adresse. L'appli cherche l'icône sur le site lui-même.
2. Tu choisis un mode :
   - **Navigateur** : le raccourci ouvre l'adresse dans le navigateur choisi, avec
     ses cookies et son bloqueur de publicité ;
   - **Appli autonome** : le site s'ouvre dans une fenêtre sans barre d'adresse
     (WebView d'Android), avec sa propre entrée dans les applis récentes.
3. Android épingle le raccourci sur l'écran d'accueil.

La liste des sites reste dans le téléphone. Il n'y a ni compte ni serveur.

## Ce que fait l'application

- Détecte les applications Android capables d'ouvrir des URL HTTPS (Cromite, Brave, Firefox, Chrome, etc.).
- Permet de choisir un navigateur différent pour chaque site.
- Ouvre le site dans le navigateur sélectionné depuis le gestionnaire.
- Crée un raccourci Android individuel qui ouvre l'URL dans le navigateur associé.
- Permet de modifier un site, changer son navigateur, rechercher dans la liste et supprimer une entrée.
- Récupère l'icône directement sur le site : manifeste Web App (icônes 192/512, etc.), balises HTML `rel=icon`, Apple touch icon et chemins favicon conventionnels.
- Met les icônes en cache local pour éviter de les télécharger à chaque affichage.
- Utilise une initiale locale uniquement si le site ne fournit aucune icône exploitable.

## Mode « Appli autonome » (depuis la 0.4.0)

Chaque site peut s'ouvrir en **appli autonome** : une fenêtre dédiée sans barre d'adresse, avec sa propre entrée (nom + icône) dans les applis récentes, comme une PWA installée — y compris pour les sites que Chrome, Brave ou Cromite refusent d'installer (LinkedIn…).

- Le raccourci d'écran d'accueil ouvre directement cette fenêtre.
- Les liens vers d'autres sites, cliqués dans la fenêtre, s'ouvrent dans le navigateur choisi pour le site.
- Envoi de fichiers, téléchargements, vidéo plein écran, couleur de barre d'état (theme-color du site) gérés.
- Les cookies/sessions sont propres à WebApp Manager (partagés entre tous les sites en mode appli), séparés des navigateurs.
- Le filtrage pub n'est pas celui du navigateur (WebView Android système).
- « Se connecter avec Google » est bloqué par Google dans les WebView : utiliser la connexion e-mail/mot de passe du site.

Le mode « Navigateur » (comportement historique) reste disponible par site.

## « Recréer tous mes raccourcis » (nouveau en 0.5.0)

Après la réinstallation de l'appli ou un changement de lanceur, des icônes peuvent rester
grises sur l'écran d'accueil. Ce bouton republie d'un coup les raccourcis de tes sites
auprès d'Android, avec leur nom, leur icône et leur lien. Les icônes grises se réparent au
chargement suivant du lanceur.

Android limite le nombre de raccourcis réparables ainsi (souvent une quinzaine). S'il y a
plus de sites, l'appli indique combien sont à recréer à la main.

## Ce que le raccourci en mode navigateur est — et n'est pas

Le raccourci est un raccourci Android qui lance une URL dans le navigateur choisi. Il ne transforme pas à lui seul un site en PWA et ne peut pas déclencher la commande interne « Installer l'application » du navigateur. Pour une PWA native, ouvre le site dans le navigateur et utilise son propre menu si le site et le navigateur proposent cette fonction.

Le raccourci utilise le navigateur et son profil existants. Par exemple, si LinkedIn et Airbnb sont tous deux associés à Cromite, ils utiliseront tous deux le profil Cromite et ses cookies. Pour séparer les sessions, utilise des navigateurs ou profils Android réellement distincts.

## Confidentialité

- La liste des sites est stockée dans les préférences privées de WebApp Manager.
- Aucun compte, aucune télémétrie, aucun serveur applicatif et aucun service tiers de favicon.
- La recherche d'icône contacte directement le site et les URL d'icônes qu'il déclare. L'icône est conservée dans le cache privé de l'application.
- Le filtrage publicitaire et anti-pistage est assuré par le navigateur choisi, pas par WebApp Manager. Le gestionnaire ne peut pas filtrer le trafic d'un autre navigateur sans mécanisme de type VPN local.
- Seules les URL HTTPS sont acceptées. Les URL avec identifiants intégrés sont refusées.
- Les icônes distantes sont limitées en taille et les redirections vers HTTP sont refusées.

## Architecture

- Kotlin / Android natif.
- Android `PackageManager` avec une requête de visibilité limitée aux gestionnaires HTTPS pour détecter les navigateurs installés.
- `Intent.ACTION_VIEW` explicite vers le package choisi pour ouvrir chaque site.
- `ShortcutManager` pour demander au lanceur d'épingler un raccourci par site.
- Récupération d'icône HTTP(S) directe avec cache local.
- Mode navigateur : sessions, cookies, mots de passe et protections gérés par les navigateurs choisis.
- Mode appli autonome : `WebAppActivity` (WebView système), une tâche Android par site (`documentLaunchMode=intoExisting`).

## Compilation Windows 11 sans Android Studio

Le projet inclut `setup-windows.bat` et `setup-windows.ps1`.

1. Extraire le ZIP.
2. Lancer `setup-windows.bat`. Le script installe JDK 17 ou 21 Eclipse Temurin et les Android SDK Command-line Tools officiels, vérifie le SHA-256 de l'archive Google, puis installe Android SDK Platform 36, Build Tools 36 et Platform Tools.
3. Accepter les licences Android lorsque demandé.
4. Lancer `build.bat`.
5. APK généré : `app/build/outputs/apk/debug/app-debug.apk`.

Aucun Git ni Android Studio n'est nécessaire. Une connexion Internet et plusieurs centaines de Mo de téléchargement sont nécessaires lors de la première installation. Le script télécharge Gradle 8.13 si nécessaire.

## Compilation Linux sans Android Studio ni Git

Scripts fournis : `setup-linux.sh`, `build-linux.sh` et `install-apk-linux.sh`.

### Ubuntu / Debian

1. Extraire le ZIP et ouvrir un terminal dans le dossier `WebAppManager`.
2. Rendre les scripts exécutables si nécessaire : `chmod +x ./*.sh`.
3. Lancer `./setup-linux.sh`. Sur MX Linux, Debian et Ubuntu, le script accepte un JDK 17 ou 21 déjà installé. Si Java est absent, il tente OpenJDK 17 puis OpenJDK 21 selon les dépôts disponibles. Il télécharge les Android SDK Command-line Tools depuis Google, vérifie leur SHA-256, puis installe Platform 36, Build Tools 36.0.0 et Platform Tools.
4. Lire les licences Android affichées et les accepter explicitement si tu es d'accord.
5. Lancer `./build-linux.sh`.
6. APK généré : `app/build/outputs/apk/debug/app-debug.apk`.

### Autres distributions Linux

Le script d'installation automatique des paquets est prévu pour Debian/Ubuntu. Sur Fedora, Arch, openSUSE ou une autre distribution, installe d'abord un JDK 17 ou 21, `curl`, `unzip` et `sha256sum` avec le gestionnaire de paquets de ta distribution, puis lance `./setup-linux.sh`. Le script réutilise le Java existant (version 17 ou 21) et installe les outils Android dans `$ANDROID_SDK_ROOT` (ou par défaut `~/Android/Sdk`).

### Installer sur un téléphone Android par USB

Active les options développeur et le débogage USB, branche le téléphone, accepte l'autorisation RSA, puis lance `./install-apk-linux.sh`. Tu peux aussi copier manuellement l'APK sur le téléphone.

Le script de compilation télécharge Gradle 8.13 depuis le site officiel et vérifie son empreinte SHA-256 avant extraction. Aucun Android Studio, Git, compte ou service de compilation distant n'est requis. Une connexion Internet et plusieurs centaines de Mo d'espace disque sont nécessaires lors de la première préparation.

## Installation sur le téléphone

Avec ADB et le débogage USB activé, lance `install-apk.bat` sous Windows ou `./install-apk-linux.sh` sous Linux. Tu peux aussi copier l’APK sur le téléphone et l’installer manuellement.

## Limites connues

- Android ne fournit pas d'API publique pour déclencher à distance la commande d'installation PWA interne à Cromite, Brave ou un autre navigateur.
- Les raccourcis épinglés sont confirmés par le lanceur Android. Selon le lanceur, l'icône peut être recadrée.
- Certains sites bloquent les requêtes d'icônes directes, utilisent des icônes SVG non décodées ou n'exposent pas de manifeste ; dans ce cas, le programme essaie les autres icônes du site puis utilise une initiale.
- La liste des navigateurs peut inclure une application Android qui déclare pouvoir ouvrir les liens HTTPS, même si ce n'est pas un navigateur généraliste. Vérifie le nom affiché avant de l'associer à un site.
- L'APK de la page Releases et celui que tu compiles n'ont pas la même signature : pour passer de l'un à l'autre, il faut désinstaller, ce qui efface la liste des sites.
- L'APK produit par `build.bat` est signé avec la clé de debug de ton PC : compile toujours sur le même PC pour pouvoir installer une mise à jour par-dessus.

## Licence

Copyright (C) 2026 fLO

WebApp Manager est un logiciel libre : tu peux le redistribuer et le modifier selon les termes de la **GNU General Public License**, version 3 ou, à ton choix, toute version ultérieure. Il est fourni **sans aucune garantie**. Le texte complet est dans [LICENSE](LICENSE).

En résumé : chacun peut utiliser, étudier, modifier et partager ce projet, à condition que toute version redistribuée reste sous la même licence, avec son code source.
