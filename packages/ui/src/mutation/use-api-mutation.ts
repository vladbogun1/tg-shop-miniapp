"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { buildMutationOptions, newGuard, releaseHold, type ApiMutationConfig } from "./api-mutation";

/**
 * Единственный способ записи на сервер из экрана. `isPending` — для `disabled`/`loading` кнопки
 * (второе нажатие в полёте всё равно игнорируется). Ошибка → тост, успех → тост и invalidate по конфигурации.
 */
export function useApiMutation<TData, TVars = void>(config: ApiMutationConfig<TData, TVars>) {
  const qc = useQueryClient();
  const [guard] = useState(newGuard);
  // The key lives in this hook's state and dies with the screen: nothing to protect after unmount, so the reload ban goes too.
  useEffect(() => () => releaseHold(guard), [guard]);
  return useMutation(buildMutationOptions(qc, config, guard));
}
