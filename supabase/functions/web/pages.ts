// Pages publiques : /privacy, /terms, /licenses, /delete-account (lien exigé par Google Play).
// Textes juridiques rédigés sans relecture par un juriste.

const CONTACT = `<a href="mailto:bagaassami009@gmail.com">bagaassami009@gmail.com</a>`;

const STYLE = `
:root{color-scheme:light dark;--bg:#f7f8fa;--fg:#14171c;--muted:#5b6472;--card:#fff;--line:#dfe3ea;--accent:#1f6feb}
@media (prefers-color-scheme:dark){:root{--bg:#0f1216;--fg:#e8ebf0;--muted:#9aa4b2;--card:#171b21;--line:#2a313b;--accent:#5b9cff}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font:16px/1.6 system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
main{max-width:720px;margin:0 auto;padding:32px 16px 64px}h1{font-size:1.6rem;margin:0 0 8px}h2{font-size:1.15rem;margin:28px 0 8px}
p,li{color:var(--fg)}.muted{color:var(--muted)}.card{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:20px;margin-top:20px}
label{display:block;font-weight:600;margin-bottom:6px}input{width:100%;padding:12px;border-radius:8px;border:1px solid var(--line);background:var(--bg);color:var(--fg);font-size:16px}
button{margin-top:14px;padding:12px 18px;border:0;border-radius:8px;background:#c62828;color:#fff;font-weight:600;font-size:16px;cursor:pointer}
a{color:var(--accent)}nav{display:flex;gap:16px;margin-bottom:24px;font-size:.95rem}`;

export function page(title: string, body: string): Response {
  const html = `<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title} · SignalTrack</title><style>${STYLE}</style></head><body><main>
<nav><a href="/privacy">Confidentialité</a><a href="/terms">Conditions</a><a href="/licenses">Licences</a><a href="/delete-account">Supprimer mon compte</a></nav>
${body}</main></body></html>`;
  return new Response(html, {
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; form-action 'self'",
      "X-Content-Type-Options": "nosniff",
      "Referrer-Policy": "no-referrer",
    },
  });
}

export const privacy = () => page("Politique de confidentialité", `
<h1>Politique de confidentialité</h1><p class="muted">Dernière mise à jour : 24 décembre 2026.</p>
<h2>Qui est responsable ?</h2><p>SignalTrack est édité par Assami BAGA, à titre personnel, responsable des traitements décrits ici. Contact : ${CONTACT}.</p>
<h2>Sans compte, rien ne quitte votre téléphone</h2><p>Les mesures Bluetooth et Wi-Fi, l'historique et les réglages restent sur votre téléphone. L'éditeur n'y a pas accès.</p>
<h2>Avec un compte</h2><ul>
<li><strong>Compte</strong> : adresse e-mail, identifiant, méthode de connexion (e-mail, Google ou Apple), nom de profil. Cet identifiant de connexion est commun aux services hébergés par l'éditeur sur le même serveur.</li>
<li><strong>Synchronisation</strong>, après votre accord explicite et retirable : noms de vos appareils, règles d'alerte, réglages, mesures agrégées par minute, notes, journal. Jamais l'adresse Bluetooth de vos appareils ni les mesures brutes.</li>
<li><strong>Dernier lieu</strong>, seulement si vous l'activez pour un appareil : position du téléphone à la dernière détection, gardée sur ce téléphone, jamais envoyée.</li>
<li><strong>Sentinelle</strong>, après un accord dédié : jeton de notification, signal de présence des téléphones, événements de perte et de retour, dernière détection (heure et pièce, jamais de position GPS).</li>
<li><strong>Diagnostic de la ligne</strong> : agrégats de latence, de perte et de gigue.</li>
<li><strong>Rapports partagés</strong> : uniquement le contenu que vous choisissez, pour la durée choisie.</li>
<li><strong>Sécurité</strong> : votre adresse IP est traitée pour limiter les abus du service.</li></ul>
<h2>Bases légales</h2><p>Exécution du service que vous demandez (compte, rapports) ; votre consentement (synchronisation, sentinelle), retirable à tout moment ; intérêt légitime de l'éditeur à protéger le service (limitation des abus).</p>
<h2>Destinataires</h2><p>Aucune donnée n'est vendue. Elles sont traitées par : l'hébergeur du serveur, OVHcloud (OVH SAS, 2 rue Kellermann, 59100 Roubaix, France) ; le cas échéant un fournisseur d'e-mails (Brevo ou Scaleway) ; Google (notifications Firebase, connexion Google) et Apple (notifications, connexion Apple). Google et Apple peuvent traiter des données aux États-Unis, sous les garanties prévues par le RGPD (clauses contractuelles types ou cadre de protection des données UE et États-Unis).</p>
<h2>Durées de conservation</h2><p>Mesures : 30 jours par défaut, réglable. Événements de la sentinelle et statuts de notification : 30 jours. Journal : 400 jours au plus. Compte : jusqu'à sa suppression. Copies de sauvegarde : effacées à la première mise à jour du serveur qui suit un délai de 30 jours.</p>
<h2>Vos droits</h2><p>Accès, rectification, effacement (dans l'application ou sur <a href="/delete-account">cette page</a>), portabilité (export CSV et JSON), opposition, limitation. Écrivez à ${CONTACT} : réponse sous un mois. Vous pouvez aussi saisir la CNIL (<a href="https://www.cnil.fr">cnil.fr</a>).</p>
<h2>Âge minimal</h2><p>La création d'un compte est réservée aux personnes de 15 ans ou plus.</p>
<h2>Aucun traceur publicitaire</h2><p>L'application ne contient ni publicité ni outil de pistage.</p>`);

export const terms = () => page("Conditions d'utilisation", `
<h1>Conditions d'utilisation</h1><p class="muted">Dernière mise à jour : 24 décembre 2026.</p>
<h2>Éditeur et hébergeur</h2><p>Éditeur : Assami BAGA, ${CONTACT}. Hébergeur : OVH SAS, 2 rue Kellermann, 59100 Roubaix, France, téléphone 09 72 10 10 07.</p>
<h2>Usage autorisé</h2><p>SignalTrack sert à suivre vos propres appareils, ou ceux dont le propriétaire est d'accord, et à mesurer votre propre réseau.</p>
<h2>Usages interdits</h2><ul><li>Pister une personne à son insu.</li><li>Scanner des réseaux ou des machines de tiers.</li><li>Contourner les limites techniques du service.</li></ul>
<h2>Nature des mesures</h2><p>La force du signal (RSSI) est une estimation bruitée. L'application n'est ni un outil de sécurité ni un dispositif de localisation précise.</p>
<h2>Disponibilité</h2><p>Le service est fourni sans garantie de disponibilité continue ; l'application reste utilisable hors ligne.</p>
<h2>Compte</h2><p>Réservé aux personnes de 15 ans ou plus. Vous pouvez le supprimer à tout moment. L'éditeur peut suspendre un compte utilisé à des fins interdites.</p>
<h2>Responsabilité</h2><p>L'éditeur ne répond pas des pertes ou vols d'objets, ni des alertes manquées ou tardives : ne fondez pas la sécurité d'une personne ou d'un bien sur l'application. Rien ici ne limite les droits que la loi vous garantit en tant que consommateur.</p>
<h2>Droit applicable et litiges</h2><p>Droit français. En cas de difficulté, écrivez d'abord à ${CONTACT}. À défaut d'accord, les tribunaux compétents sont ceux désignés par la loi.</p>`);

// § 19 : bibliothèques embarquées dans l'application (gradle/libs.versions.toml). L'inventaire complet est le SBOM de chaque version.
export const licenses = () => page("Licences open source", `
<h1>Licences open source</h1>
<h2>Apache License 2.0</h2>
<p>Kotlin, kotlinx (coroutines, serialization, datetime), Compose Multiplatform, AndroidX (Activity, Core, WorkManager, Glance,
Lifecycle, Security, Credentials, SQLite), Ktor, SQLDelight, Kable, Firebase Cloud Messaging.</p>
<p><a href="https://www.apache.org/licenses/LICENSE-2.0">Texte de la licence Apache 2.0</a></p>
<h2>MIT</h2><p>supabase-kt, © les contributeurs de supabase-kt.</p>
<p>Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation
files, to deal in the Software without restriction, subject to including the copyright notice and this permission notice in all
copies. THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND.</p>
<h2>SQLCipher (BSD)</h2>
<p>Copyright (c) Zetetic LLC. All rights reserved. Redistribution and use in source and binary forms, with or without
modification, are permitted provided that redistributions reproduce the above copyright notice, this list of conditions and the
disclaimer, and that the name of ZETETIC LLC is not used to endorse derived products without permission. THIS SOFTWARE IS
PROVIDED BY ZETETIC LLC "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES ARE DISCLAIMED.</p>
<p><a href="https://www.zetetic.net/sqlcipher/license/">Texte complet</a></p>
<h2>Services Google (conditions du SDK Android)</h2><p>Google Play services Auth, Google Identity (googleid).</p>`);

export const deletionForm = () => page("Supprimer mon compte", `
<h1>Supprimer mon compte SignalTrack</h1>
<p>Vous pouvez supprimer votre compte depuis l'application (Réglages, Compte, Supprimer mon compte) ou avec ce formulaire, sans réinstaller l'application.</p>
<p>Seront supprimées vos données SignalTrack : vos appareils, règles, mesures synchronisées, événements, rapports partagés et jetons de notification. Les copies de sauvegarde sont effacées à la première mise à jour du serveur qui suit un délai de 30 jours. Les données restées sur vos téléphones ne sont pas concernées. Votre identifiant de connexion (e-mail) est supprimé aussi, sauf s'il sert à un autre service du même serveur.</p>
<div class="card"><form id="f"><label for="email">Adresse e-mail du compte</label>
<input id="email" name="email" type="email" required autocomplete="email">
<button type="submit">Recevoir le lien de confirmation</button></form><p id="msg" class="muted" role="status"></p></div>
<script>
document.getElementById('f').addEventListener('submit', async (e) => {
  e.preventDefault();
  const msg = document.getElementById('msg');
  msg.textContent = 'Envoi…';
  const r = await fetch('/delete-account', {method: 'POST', headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({email: document.getElementById('email').value})});
  msg.textContent = r.status === 202
    ? 'Si un compte existe avec cette adresse, un e-mail de confirmation vient d’être envoyé. Le lien est valable 24 heures.'
    : 'La demande n’a pas pu être envoyée. Réessayez plus tard.';
});
</script>`);

export const deletionConfirm = (token: string) => page("Confirmer la suppression", `
<h1>Confirmer la suppression du compte</h1>
<p>Cette action est définitive : toutes vos données SignalTrack seront supprimées. Votre identifiant de connexion est supprimé aussi, sauf s'il sert à un autre service du même serveur.</p>
<div class="card"><button id="b" type="button">Supprimer définitivement mon compte</button><p id="msg" class="muted" role="status"></p></div>
<script>
const token = ${JSON.stringify(token).replace(/</g, "\\u003c")};
document.getElementById('b').addEventListener('click', async () => {
  const msg = document.getElementById('msg');
  msg.textContent = 'Suppression…';
  const r = await fetch('/delete-account', {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({token})});
  msg.textContent = r.ok ? 'Votre compte SignalTrack a été supprimé.' : 'Lien invalide ou expiré : refaites une demande.';
  document.getElementById('b').disabled = true;
});
</script>`);
