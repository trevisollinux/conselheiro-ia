# Publicação do Unusual Stickers na Google Play

O workflow **Build Unusual Stickers** gera a release do GitHub e, quando o commit veio de um PR mesclado na `main`, envia o mesmo AAB assinado à faixa de produção da Google Play. O merge é a aprovação no GitHub. O workflow calcula o `versionCode` pelo número do build e mantém o `versionName` definido no Gradle.

## Configuração inicial

1. No Google Cloud, habilite a **Google Play Developer API** e crie uma conta de serviço.
2. Na Play Console, em **Usuários e permissões**, convide o e-mail da conta de serviço e dê acesso apenas ao **Unusual Stickers** (`com.trevisolli.unusualstickers`), com permissão de publicação em produção.
3. No GitHub, em **Settings → Environments**, crie o ambiente `google-play`, permita deploys da branch `main` e deixe **Required reviewers** desativado. Crie o segredo de ambiente `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON` com o conteúdo do JSON da conta de serviço.
4. Para que a Google Play publique assim que aprovar a atualização, deixe a **Publicação gerenciada** desativada na visão geral de publicação do app.

Os segredos `UPLOAD_*` existentes continuam sendo usados para assinar o AAB. O JSON autoriza o envio à loja.

[Configuração da API no Google Cloud e na Play Console](https://developers.google.com/android-publisher/getting_started) · [Publicação gerenciada](https://support.google.com/googleplay/android-developer/answer/9859654)

## Envio e reexecução

Abra o PR com as alterações do app e faça merge na `main`. Na aba **Actions**, abra o build e acompanhe o job **Enviar release à Google Play**. O resultado da análise aparece na visão geral de publicação do app na Play Console.

Se já houver uma versão em análise, a API recusa o novo envio e mantém a análise anterior. Quando ela terminar, use **Re-run failed jobs** na execução correspondente para enviar aquele mesmo AAB. Uma versão que já consta na faixa de produção é reconhecida e não é reenviada.
