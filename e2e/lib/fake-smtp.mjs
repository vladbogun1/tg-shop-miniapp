#!/usr/bin/env node
/**
 * Stand-in for the mail server (the customer and money suites point MAIL_HOST / MAIL_PORT here): takes every letter,
 * sends none. Lets in any mailbox whose password is not «wrong…».
 *
 *   GET  /__e2e/letters?to=<address>  — the letters taken so far, in order: [{to, text, via}] (text = the plain part)
 *   POST /emails                      — stand-in for Resend (MAIL_RESEND_URL): refuses a key «wrong…» and a sender on
 *                                       «unverified…»; after POST /__e2e/resend?quota=on its daily limit is used up
 *   POST /smtp/email                  — stand-in for Brevo (MAIL_BREVO_URL), with the same «wrong…» and «unverified…»;
 *   GET  /senders/domains/<domain>      POST /__e2e/brevo?quota=on
 */
import http from "node:http";
import net from "node:net";

const smtpPort = Number(process.env.E2E_FAKE_SMTP_PORT || 18193);
const httpPort = Number(process.env.E2E_FAKE_SMTP_HTTP_PORT || 18192);

const letters = [];

/** The text/plain part of a letter as the reader sees it. */
function plainText(raw) {
  const at = raw.search(/^content-type: text\/plain/im);
  if (at < 0) return "";
  const part = raw.slice(at);
  const start = part.indexOf("\r\n\r\n");
  const headers = part.slice(0, start);
  // The other headers of the part may stand above its Content-Type.
  const above = raw.slice(0, at).split(/\r\n--/).pop();
  const encoding = /content-transfer-encoding:\s*(\S+)/i.exec(headers + "\r\n" + above)?.[1]?.toLowerCase();
  const body = part.slice(start + 4).split(/\r\n--/)[0];
  if (encoding === "base64") return Buffer.from(body, "base64").toString("utf8");
  if (encoding === "quoted-printable") {
    const bytes = body.replace(/=\r\n/g, "").replace(/=([0-9A-F]{2})/gi, (_, h) => String.fromCharCode(parseInt(h, 16)));
    return Buffer.from(bytes, "latin1").toString("utf8");
  }
  return Buffer.from(body, "latin1").toString("utf8");
}

const base64 = (s) => Buffer.from(s, "base64").toString("utf8");

net
  .createServer((socket) => {
    socket.setEncoding("latin1");
    const say = (line) => socket.write(`${line}\r\n`);
    const signIn = (password) => say(password.startsWith("wrong") ? "535 5.7.8 Username and Password not accepted" : "235 2.7.0 Accepted");
    let buffer = "";
    let to = [];
    /** What the next line is: a command, the two answers of AUTH LOGIN, or the letter itself. */
    let expects = "command";

    function command(line) {
      const verb = line.slice(0, 4).toUpperCase();
      if (verb === "EHLO") return socket.write("250-fake\r\n250-AUTH PLAIN LOGIN\r\n250 8BITMIME\r\n");
      if (verb === "AUTH") {
        const [, how, data] = line.split(" ");
        if (how.toUpperCase() === "PLAIN" && data) return signIn(base64(data).split("\0")[2] ?? "");
        expects = data ? "password" : "user";
        return say(data ? "334 UGFzc3dvcmQ6" : "334 VXNlcm5hbWU6");
      }
      if (verb === "RCPT") to.push(/<(.*?)>/.exec(line)?.[1] ?? "");
      if (verb === "DATA") {
        expects = "letter";
        return say("354 go ahead");
      }
      if (verb === "QUIT") {
        say("221 bye");
        return socket.end();
      }
      say("250 ok");
    }

    say("220 fake");
    socket.on("error", () => {});
    socket.on("data", (chunk) => {
      buffer += chunk;
      for (;;) {
        const end = expects === "letter" ? "\r\n.\r\n" : "\r\n";
        const i = buffer.indexOf(end);
        if (i < 0) return;
        const piece = buffer.slice(0, i);
        buffer = buffer.slice(i + end.length);
        if (expects === "letter") {
          const text = plainText(piece.replace(/\r\n\.\./g, "\r\n."));
          letters.push(...to.map((address) => ({ to: address, text, via: "smtp" })));
          to = [];
          expects = "command";
          say("250 taken");
        } else if (expects === "user") {
          expects = "password";
          say("334 UGFzc3dvcmQ6");
        } else if (expects === "password") {
          expects = "command";
          signIn(base64(piece));
        } else {
          command(piece);
        }
      }
    });
  })
  .listen(smtpPort, "127.0.0.1");

let quotaUsedUp = false;
/** Resend names it in a header of every answer on the free plan. */
let usedToday = 0;

/** Resend's answers as the real API gave them (29.12.2026) and as its docs list them. */
function resend(authorization, letter) {
  if (authorization.startsWith("Bearer wrong")) return [401, { statusCode: 401, name: "validation_error", message: "API key is invalid" }];
  if (letter.from.includes("@unverified")) {
    return [403, { statusCode: 403, name: "validation_error", message: "The `unverified.test` domain is not verified. Please, add and verify your domain." }];
  }
  if (quotaUsedUp) return [429, { statusCode: 429, name: "daily_quota_exceeded", message: "You have exceeded your daily email sending quota." }];
  letters.push(...letter.to.map((to) => ({ to, text: letter.text, via: "resend" })));
  usedToday += letter.to.length;
  return [200, { id: String(letters.length) }, { "x-resend-daily-quota": String(usedToday) }];
}

let brevoSpent = false;

/** Brevo's answers as developers.brevo.com lists them. */
function brevo(key, path, letter) {
  if (key.startsWith("wrong")) return [401, { code: "unauthorized", message: "Key not found" }];
  if (path.startsWith("/senders/domains/")) {
    const known = !path.includes("unverified");
    return known ? [200, { verified: true, authenticated: true }] : [404, { code: "document_not_found", message: "Domain does not exist" }];
  }
  if (brevoSpent) return [402, { code: "not_enough_credits", message: "You do not have enough credits" }];
  letters.push(...letter.to.map((to) => ({ to: to.email, text: letter.textContent, via: "brevo" })));
  return [201, { messageId: String(letters.length) }];
}

http
  .createServer(async (req, res) => {
    const url = new URL(req.url, "http://localhost");
    const answer = (status, body, headers) => {
      res.writeHead(status, { "content-type": "application/json; charset=utf-8", ...headers });
      res.end(JSON.stringify(body));
    };
    const body = async () => {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      return chunks.length ? JSON.parse(Buffer.concat(chunks).toString("utf8")) : null;
    };
    if (req.method === "POST" && url.pathname === "/emails") {
      return answer(...resend(req.headers.authorization ?? "", await body()));
    }
    if (url.pathname === "/smtp/email" || url.pathname.startsWith("/senders/domains/")) {
      return answer(...brevo(req.headers["api-key"] ?? "", url.pathname, await body()));
    }
    if (req.method === "POST" && url.pathname === "/__e2e/brevo") {
      brevoSpent = url.searchParams.get("quota") === "on";
      return answer(200, { brevoSpent });
    }
    if (req.method === "POST" && url.pathname === "/__e2e/resend") {
      if (url.searchParams.has("quota")) quotaUsedUp = url.searchParams.get("quota") === "on";
      if (url.searchParams.has("used")) usedToday = Number(url.searchParams.get("used"));
      return answer(200, { quotaUsedUp });
    }
    const to = url.searchParams.get("to");
    return answer(200, letters.filter((l) => !to || l.to === to));
  })
  .listen(httpPort, () => console.log(`fake smtp :${smtpPort}, letters at :${httpPort}`));
