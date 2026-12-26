"use client";

import { useEffect } from "react";
import { announceCaught } from "@shop/core/caught-error";
import { recoverFromChunkError, retryAfterError } from "@shop/core/chunk-recovery";
import { ErrorScreen } from "@/components/errors/ErrorScreen";

export default function ErrorPage({ error, reset }: { error: Error & { digest?: string }; reset: () => void }) {
  useEffect(() => {
    console.error(error);
    announceCaught(error, "boundary");
    recoverFromChunkError(error);
  }, [error]);
  return <ErrorScreen code={500} onRetry={retryAfterError(error, reset)} />;
}
