import { describe, expect, it } from "vitest";
import { emailSuggestion, isEmail } from "./email";

describe("isEmail", () => {
  it.each(["name@gmail.com", " Name.Surname+shop@Ukr.net ", "o'neil@mail.co.uk"])("принимает %s", (v) => expect(isEmail(v)).toBe(true));
  it.each(["", "name", "name@", "@gmail.com", "name@gmail", "na me@gmail.com", "name@gmail..com", "имя@gmail.com"])("не принимает «%s»", (v) =>
    expect(isEmail(v)).toBe(false),
  );
});

describe("emailSuggestion", () => {
  it.each([
    ["a@gmial.com", "a@gmail.com"],
    ["a@gmal.com", "a@gmail.com"],
    ["a@gmaill.com", "a@gmail.com"],
    ["a@gmail.con", "a@gmail.com"],
    ["a@gmail.co", "a@gmail.com"],
    ["A@Ukr.nett", "a@ukr.net"],
    ["a@iclod.com", "a@icloud.com"],
  ])("%s → %s", (typed, fixed) => expect(emailSuggestion(typed)).toBe(fixed));
  it.each(["a@gmail.com", "a@mail.com", "a@i.ua", "a@chisetup.com.ua", "a@company.com", "a", "@gmial.com"])("%s — без подсказки", (v) =>
    expect(emailSuggestion(v)).toBeNull(),
  );
});
