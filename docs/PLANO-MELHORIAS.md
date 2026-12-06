# Plano de Execução — Melhorias do Consigliere (`:app`)

Arquivo vivo de acompanhamento das melhorias aprovadas para o **Consigliere** (distribuído via APK; itens exclusivos da Google Play Store e o módulo `:sticker` ficam de fora).

## Ordem de Prioridade
1. **Etapa 1 — Parte 1 (Uso Real: WhatsApp/E-mail, Vendas, Boletos e BolePix)** ✅
2. **Etapa 2 — Parte 3 (Conversa por Voz Rápida & Econômica, IA, Clipboard e Backup QR)** ✅
3. **Etapa 3 — Parte 4 (APK Release Fluido, Refresh Paralelo + OkHttp, `AtomicFile` e Bateria/RAM)** ✅
4. **Etapa 4 — Parte 5 (Modularização da `MainActivity`, Testes Unitários e CI)** ✅

---

## Checklist Detalhado

### Etapa 1 — Parte 1: Uso Real no Dia a Dia (Prioridade Máxima)
- [x] **1A. Confiabilidade de WhatsApp e E-mail (sem precisar reiniciar o celular)**
  - [x] Religar `NotificationWatcher.rebind()`, `RefreshWorker.schedule()`, `Briefing.scheduleAll()` e `MailWorker.schedule()` no `BootReceiver` (`BOOT_COMPLETED` e `MY_PACKAGE_REPLACED`) e dentro do `RefreshWorker`.
  - [x] Disparar checagem imediata do IMAP (`MailWorker.runNow`) quando chegar notificação push do Gmail (e cair para a notificação se o IMAP estiver com erro).
  - [x] Ampliar `RuleParser` e `Brain.fromNotification` (convites cotidianos, horários como *"umas 3 da tarde"* / *"9 e meia"*, datas *"10 de dez"* / *"10/dez"* / ISO / *"fds"*) para não descartar compromissos reais antes da IA.
  - [x] Enviar janela recente da conversa do WhatsApp (`WhatsAppContext.combineWindow`) e aceitar `MessagingStyle` mesmo quando `person == null`.
  - [x] Não interromper `Intake.process` quando `Bills.scan` encontrar conta numa mensagem que também contém compromisso marcado.
- [x] **1B. Ignorar Vendas e Valores a Receber**
  - [x] Bloquear falsos positivos de cobrança em `BillDetails.isIncomingSaleOrCredit` / `Bills.kt` para notificações/e-mails de venda, repasse, saldo a liberar, estorno, Pix recebido e pagamentos cuja obrigação é do comprador.
  - [x] Ajustar `Brain.kt` (`EXTRACT_SYSTEM` e pré-filtro) para ignorar pagamentos de terceiros/vendas.
- [x] **1C. Detector Completo de Boletos**
  - [x] Aceitar `&nbsp;` (`\u00A0`), quebras de linha, hífens (contas de consumo/DAS de 48 dígitos) e códigos de barras de 44 dígitos, validando dígitos verificadores FEBRABAN (Módulo 10/11) e convertendo 44 → linha digitável.
  - [x] Preservar boletos/Pix em e-mails encaminhados (`<blockquote>` em `MailSource.kt` e citações em `Bills.kt`).
- [x] **1D. BolePix (QR Code Pix em PDF/Print) + Ficha Rica do Boleto**
  - [x] Ler anexos `.pdf` no `MailSource.kt` e aceitar compartilhamento de `application/pdf` no `ConfirmActivity` + `AndroidManifest.xml` + menu `➕` do `ChatPanel` (tudo fora da UI thread).
  - [x] Extrair código `000201...` (Pix Copia e Cola) direto da imagem do QR Code no PDF/print/foto via `PdfRenderer` + `ZXing` (`PdfBillReader.kt`, página inteira + recortes em grade para QRs pequenos em folha A4) e copiar automaticamente ao compartilhar.
  - [x] Extrair metadados ricos (beneficiário oficial do QR Pix / cedente, referência/assunto, banco emissor FEBRABAN, valor e vencimento do fator FEBRABAN / EMV Pix).
  - [x] Exibir card rico em **Contas a pagar** (`TodayTab.kt`), `ConfirmActivity` e notificações com ambos os botões quando híbrido (`⚡ Copiar Pix` + `📋 Boleto`).

### Etapa 2 — Parte 3: Voz Rápida & Econômica, IA e UX (Prioridade Alta)
- [x] **3A. Conversa por Voz Ultra-Rápida e Econômica (sem depender do Gemini Live)**
  - [x] Eliminar gargalos da conversa por voz padrão (`VoiceActivity` e `WakeVoiceService`): remover `MailSource.peek()` bloqueante na conversa por voz, usar modelo leve (`flash-lite`) com prompt enxuto de voz e `AiThinking.NONE` (`thinkingBudget = 0`), pré-aquecer o TTS do Google em `pt-BR` na abertura, ativar `stream = true` quando usar `GeminiVoice`, cortar silêncio acumulado no `WakeBuffer` (~5× menos áudio enviado) e reduzir espera de fim de fala (`520 ms`).
  - [x] Melhorar também o `GeminiLive` (opcional): evitar envio contínuo de áudio durante silêncio, rodar `toolCall` fora do loop de recepção, chave via header `x-goog-api-key` e adicionar funções `criar_evento`, `criar_tarefa` e `guardar_memoria`.
- [x] **3B. IA com JSON Nativo + Economia de Tokens**
  - [x] Ativar `responseMimeType = "application/json"` (Gemini) e `response_format = json_object` (OpenAI) nas chamadas estruturadas (`AiClient.kt`).
  - [x] Em `Assistant.kt`, só consultar IMAP / enviar bloco de 40 notificações quando a mensagem pedir contexto de mensagens/e-mail ou for conversa aberta, isolando dados externos com tags `<mensagens_referencia>`.
- [x] **3C. Fim do Toast Involuntário de Área de Transferência (Android 12+)**
  - [x] Usar `primaryClipDescription` em `ChatPanel.kt` para mostrar o chip *"📋 Usar texto copiado"* sem ler o clipboard automaticamente ao abrir a tela.
- [x] **3D. QR Code de Backup Completo + `FLAG_SECURE`**
  - [x] Exportar chaves de todos os provedores salvos + e-mail/senha IMAP + preferências de voz (`Settings.kt`) e proteger a janela do diálogo QR com `FLAG_SECURE` (`MainActivity.kt`).

### Etapa 3 — Parte 4: Velocidade do APK, Rede, Stores e Bateria
- [x] **4A. APK em Modo Release + R8 (mantendo assinatura `fixed` para instalar por cima)**
  - [x] Configurar `release` com `signingConfigs.getByName("fixed")` quando `UPLOAD_KEYSTORE_PATH` não estiver definido, ativar R8 (`isMinifyEnabled = true` + `isShrinkResources = true` + `proguard-rules.pro` seguro para Vosk/JNA/JavaMail/Glance) e publicar o APK Release fluido no `build.yml`.
- [x] **4B. Refresh Paralelo + `OkHttp` Compartilhado + `AtomicJson`**
  - [x] Paralelizar Agenda, Todoist, Clima, Arte e Notion em `AgendaRepository.refresh()`.
  - [x] Unificar `Http.kt` sobre `OkHttpClient` compartilhado.
  - [x] Padronizar escrita atômica (`AtomicJson`) em `ChatStore`, `InboxStore`, `SuggestionStore`, `Briefing` e `AgendaRepository`, tirando leituras da UI thread em `MainActivity`.
- [x] **4C. Bateria e Memória**
  - [x] Trocar `WakeLock` infinito do `WakeVoiceService` por janela renovável de 15 min + `onTimeout`.
  - [x] Redimensionar obras grandes em `Backgrounds.artwork()` com `inSampleSize`.

### Etapa 4 — Parte 5: Arquitetura, Testes e CI
- [x] **5A. Organizar `MainActivity.kt`**
  - [x] Extrair `TodayTab.kt` (reduzindo ~450 linhas da `MainActivity.kt` e isolando toda a aba Hoje).
- [x] **5B. Ampliar Testes JVM e CI (`check.yml`)**
  - [x] Novos testes unitários em `ParsersTest.kt` e `GeminiLiveTest.kt` cobrindo: boletos com `&nbsp;`, quebras de linha, hífens e fator FEBRABAN; BolePix (QR Pix EMV + boleto); filtro anti-vendas/recebimentos; datas/horários flexíveis e janela de conversa picada do WhatsApp; novas tools do Gemini Live.
  - [x] Validar compilação Release com R8 (`:app:assembleRelease`) + testes unitários no `check.yml`.
