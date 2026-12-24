// E-mail transactionnel de repli : API HTTP de Scaleway Transactional Email (décision de cadrage),
// Brevo en alternative. Domaine d'envoi authentifié (SPF, DKIM, DMARC) et déclaré chez Apple.

export interface Email {
  to: string;
  subject: string;
  text: string;
}

export interface EmailSender {
  send(email: Email): Promise<boolean>;
}

type Fetch = typeof fetch;

export class ScalewayEmailSender implements EmailSender {
  constructor(
    private secretKey: string,
    private projectId: string,
    private from: { email: string; name: string },
    private region = "fr-par",
    private fetchFn: Fetch = fetch,
  ) {}

  async send(email: Email): Promise<boolean> {
    const res = await this.fetchFn(`https://api.scaleway.com/transactional-email/v1alpha1/regions/${this.region}/emails`, {
      method: "POST",
      headers: { "X-Auth-Token": this.secretKey, "content-type": "application/json" },
      body: JSON.stringify({
        from: this.from,
        to: [{ email: email.to }],
        subject: email.subject,
        text: email.text,
        project_id: this.projectId,
      }),
    });
    return res.ok;
  }
}

export class BrevoEmailSender implements EmailSender {
  constructor(private apiKey: string, private from: { email: string; name: string }, private fetchFn: Fetch = fetch) {}

  async send(email: Email): Promise<boolean> {
    const res = await this.fetchFn("https://api.brevo.com/v3/smtp/email", {
      method: "POST",
      headers: { "api-key": this.apiKey, "content-type": "application/json" },
      body: JSON.stringify({ sender: this.from, to: [{ email: email.to }], subject: email.subject, textContent: email.text }),
    });
    return res.ok;
  }
}

export class DisabledEmailSender implements EmailSender {
  send(): Promise<boolean> {
    return Promise.resolve(false);
  }
}
