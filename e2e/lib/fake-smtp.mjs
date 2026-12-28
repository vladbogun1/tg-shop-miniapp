#!/usr/bin/env node
/**
 * Stand-in for the mail server (the customer and money suites point MAIL_HOST / MAIL_PORT here): takes every letter,
 * sends none. Lets in any mailbox whose password is not «wrong…».
 *
 *   GET /__e2e/letters?to=<address>  — the letters taken so far, in order: [{to, text}] (text = the plain part)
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
          letters.push(...to.map((address) => ({ to: address, text })));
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

http
  .createServer((req, res) => {
    const to = new URL(req.url, "http://localhost").searchParams.get("to");
    res.setHeader("content-type", "application/json; charset=utf-8");
    res.end(JSON.stringify(letters.filter((l) => !to || l.to === to)));
  })
  .listen(httpPort, () => console.log(`fake smtp :${smtpPort}, letters at :${httpPort}`));
