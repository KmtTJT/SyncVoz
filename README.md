# SyncVoz para Android

> **Beta:** aplicativo experimental para Android. O comportamento depende do que cada app fornece à Acessibilidade e pode variar por aparelho, versão do Android e voz instalada. Não há garantia de funcionamento em todas as telas.

Aplicativo nativo em Kotlin que lê em voz alta texto selecionado em outros apps. Inclui uma bolinha flutuante, ditado por voz, envio manual do texto ao campo focado e OCR local como alternativa quando a árvore de acessibilidade não fornece texto.

## Requisitos

- JDK 17
- Android SDK Command-line Tools, Platform 36, Build Tools 36.1.0 e Platform-Tools (ADB)
- Celular Android com depuração USB para os testes reais

## Preparar o ambiente do zero (Windows)

1. Instale um JDK 17, por exemplo o Eclipse Temurin 17: <https://adoptium.net/temurin/releases/?version=17>.
2. Baixe o pacote **Command line tools only** para Windows: <https://developer.android.com/studio#command-line-tools-only>. Extraia em `%LOCALAPPDATA%\Android\Sdk\cmdline-tools\latest`, de forma que `bin\sdkmanager.bat` exista nesse diretório.
3. No terminal PowerShell do VS Code, configure as ferramentas (ajuste `JAVA_HOME` para a pasta real do JDK):

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17'
$env:ANDROID_SDK_ROOT = "$env:LOCALAPPDATA\Android\Sdk"
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_SDK_ROOT\platform-tools;$env:ANDROID_SDK_ROOT\cmdline-tools\latest\bin;$env:Path"
java -version
sdkmanager.bat --sdk_root="$env:ANDROID_SDK_ROOT" --licenses
sdkmanager.bat --sdk_root="$env:ANDROID_SDK_ROOT" "platform-tools" "platforms;android-36" "build-tools;36.1.0"
```

Aceite as licenças solicitadas. O wrapper do projeto baixa o Gradle 8.13 e as dependências na primeira compilação; é necessária conexão à internet para essa etapa. O modelo OCR é bundled e não precisa ser baixado para reconhecer imagens; consulte a seção de privacidade para as métricas técnicas que o SDK pode transmitir.

## Compilar e instalar

Abra a pasta do repositório no VS Code e, no PowerShell:

```powershell
.\gradlew.bat assembleDebug
adb devices
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

O APK de depuração será gerado em `app\build\outputs\apk\debug\app-debug.apk`.
Autorize a depuração USB no celular. Depois da instalação, ative manualmente o serviço em **Configurações > Acessibilidade** e permita a sobreposição; a permissão do microfone é solicitada quando o ditado é iniciado.

## Estado por aplicativo e limitações conhecidas

| Aplicativo | O que foi confirmado | Limitações ou validação pendente |
| --- | --- | --- |
| Chrome | Seleção pela árvore de acessibilidade, leitura em voz alta, destaque de frase e envio de texto ao campo focado. | O destaque de palavra ainda não foi confirmado pelo usuário neste app. |
| YouTube | Seleção e leitura de comentários usando OCR local; o destaque de frase e o envio ao campo foram testados. | O destaque da palavra atual não funciona. O botão Enviar pode depender do que o app expõe para o campo. |
| Instagram | O destaque de palavra durante a leitura e o envio em campo vazio foram testados. | Telas que bloqueiam captura não podem usar o fallback OCR. |
| TikTok | O destaque de palavra durante a leitura e o envio em campo vazio foram testados. | Telas que bloqueiam captura não podem usar o fallback OCR. |
| WhatsApp | O destaque de palavra durante a leitura foi testado. | Enviar acrescenta “Mensagem” ao texto em campo vazio; não há correção segura confirmada. |
| Internet Archive | Texto aberto reconhecido/selecionado por acessibilidade ou OCR foi testado. | Livros emprestados ou protegidos não são lidos; não tentamos contornar as proteções. |
| Facebook | — | Ainda não testado. |

O OCR exige Android 11 ou mais recente e a captura do serviço de Acessibilidade. Se um app/tela bloquear a captura, o Android pode recusá-la; o app informa a falha e não tenta contornar a proteção. O destaque de palavra também depende de o TTS informar `onRangeStart` e de o app/OCR fornecer posições utilizáveis; quando não há posição, fica somente o destaque da frase.

## Acessibilidade e privacidade

- **Sobreposição:** necessária para exibir a bolinha sobre outros apps.
- **Acessibilidade:** ativada manualmente pelo usuário nas configurações do Android. Ao tocar no alto-falante da bolinha, uma camada captura o próximo toque e consulta primeiro o texto que o app aberto disponibiliza na árvore de acessibilidade. Não é usada exploração por toque.
- Se a árvore não fornecer texto, no Android 11 ou mais recente o serviço captura a tela e usa o reconhecedor bundled do ML Kit (script latino, incluindo português). A imagem é processada em memória e não é salva nem enviada; os limites das palavras reconhecidas também são guardados. O modelo bundled evita baixar o modelo para reconhecer texto, mas isso não significa que todos os componentes do SDK sejam totalmente sem rede.
- Segundo os [termos e informações de privacidade do ML Kit](https://developers.google.com/ml-kit/terms), imagens de entrada e resultados são processados no aparelho e não enviados aos servidores do Google. O SDK pode, porém, contatar servidores e coletar métricas técnicas de uso/desempenho, como informações do dispositivo/app, eventos e códigos de erro; consulte também a [divulgação de dados do ML Kit](https://developers.google.com/ml-kit/android-data-disclosure). Isso é separado do conteúdo da imagem/OCR.
- Apps que bloqueiam a captura podem não permitir o OCR; o app informa quando o Android recusa a captura. O ponto inicial por acessibilidade usa coordenadas de caracteres quando disponíveis; caso contrário, estima a linha pela altura do bloco e informa o método na tela do app.
- Após a seleção, uma prévia das primeiras palavras, o método usado e um contorno do elemento aparecem por 5 segundos. Se não houver texto acessível, aparece “Nenhum texto encontrado aqui”.
- Quando a árvore de acessibilidade encontra texto, a leitura pt-BR começa normalmente. O OCR é usado somente como fallback e também inicia a leitura quando encontra texto; os limites das palavras ficam disponíveis para o destaque.
- A mensagem de teste fica visível por 5 segundos e informa se o texto veio da árvore ou do OCR. Se a captura falhar, mostra o código de erro retornado pelo Android.
- Durante a leitura, a frase atual recebe destaque verde claro; o destaque é escondido ao rolar para não ficar sobre o texto errado.
- Durante a leitura da tela, `onRangeStart` realça a palavra atual em verde mais escuro por cima da frase. Usa posições de caracteres da árvore ou caixas de palavras OCR já reconhecidas; se não houver geometria precisa, mantém só a frase. Não faz novas capturas por palavra.
- O botão de microfone abre uma caixa editável e usa `SpeechRecognizer` em pt-BR. A permissão de microfone só é solicitada quando a pessoa toca no botão; o áudio não é gravado pelo app. O serviço de reconhecimento escolhido pelo Android (que pode ser o Google) pode enviar áudio pela internet, conforme a política desse serviço.
- Os resultados parciais aparecem enquanto a pessoa fala. A escuta reinicia quando o reconhecedor termina uma rodada; ao encerrar, conserva o último parcial se o resultado final estiver ausente ou mais curto. Para ao tocar novamente, ao trocar de app ou após 45 segundos sem fala. Os códigos/nomes de erro são registrados no log local `LeitorSpeech`, sem texto reconhecido.
- O botão “Ouvir” lê o texto da caixa; a frase é marcada em verde claro e `onRangeStart` marca a palavra atual quando a voz oferece essa posição.
- O botão “Enviar” acrescenta o texto ao campo de entrada focado do app aberto usando `ACTION_SET_TEXT`. Não toca em “pesquisar”, “enviar” ou ações equivalentes, não altera campos de senha e informa se nenhum campo estiver focado ou se o app bloquear a alteração. Não usa área de transferência. No WhatsApp, atualmente pode acrescentar também o texto de dica “Mensagem”.
- Se a árvore de acessibilidade sinaliza `isShowingHintText` e o texto corresponde a `hintText`, o campo é tratado como vazio antes de acrescentar. Se o sinal for falso e o texto real for igual à dica, o conteúdo é preservado para evitar apagar texto legítimo; essa situação é ambígua quando o app não sinaliza corretamente. Builds de depuração registram somente indicadores booleanos desse processo, sem texto, comprimentos, pacote ou classe.
- A caixa abre compacta, cresce até cerca de 40% da tela e depois rola por dentro; o botão do cabeçalho alterna para um tamanho ampliado de até cerca de 75%. Durante o ditado, o fim do texto fica visível; “Ouvir” começa no início e acompanha a palavra. A caixa se reposiciona acima do teclado e evita o campo externo focado quando ele é detectado ao abrir. O puxador ainda permite movê-la e toques fora continuam chegando ao app de baixo.
- Desativar a Acessibilidade encerra leitura e ditado, remove as camadas, fecha o reconhecimento de voz e libera TTS e ML Kit. O app não inicia serviço em primeiro plano nem notificação fixa.
- Em builds de depuração, o log `LeitorOCRGeometry` registra apenas contagens, limites e linhas selecionadas; o texto reconhecido por OCR e os trechos enviados ao TTS não são escritos no log. Outros dados estruturais da captura permanecem somente no log local do aparelho.
- O microfone só é usado depois que a pessoa toca no botão e concede a permissão. O `SpeechRecognizer` escolhido pelo Android pode enviar o áudio ao seu provedor (por exemplo, Google); o app não grava nem envia diretamente o áudio.

Se o aparelho não tiver uma voz pt-BR offline instalada, baixe uma nas configurações de texto para fala do Android.

## Dependências e licenças

Versões resolvidas pelo Gradle para `debugRuntimeClasspath`:

| Dependência | Versão/uso | Licença/termos indicados pelos distribuidores |
| --- | --- | --- |
| `com.google.mlkit:text-recognition` e `com.google.mlkit:*` | `text-recognition` 16.0.1, dependência direta; também `common` 18.11.0, `vision-common` 17.3.0, `text-recognition-bundled-common` 17.0.0 e `vision-interfaces` 16.3.0 | Os POMs consultados referenciam os [Termos de Serviço do ML Kit](https://developers.google.com/ml-kit/terms), não a Apache-2.0. |
| `com.google.android.gms:play-services-*` | `base` 18.5.0, `basement` 18.4.0 e `tasks` 18.2.0 | O POM consultado referencia o [Contrato de Licença do Android SDK](https://developer.android.com/studio/terms.html). |
| `com.google.android.gms:play-services-mlkit-text-recognition` | 19.0.1, transitive | O POM referencia os Termos de Serviço do ML Kit. |
| AndroidX | Transitive: `core` 1.9.0, `appcompat` 1.6.1, `fragment` 1.3.6, `activity` 1.6.0, `lifecycle` 2.5.1, `annotation` 1.3.0, `collection` 1.1.0 e suporte relacionado | Apache License 2.0, conforme os POMs AndroidX. |
| Kotlin | Plugin/stdlib 2.2.21; coroutines 1.6.1; annotations 13.0 | Apache License 2.0, conforme os POMs correspondentes. |
| Firebase components/encoders e Android Data Transport | Firebase components/encoders 16.1.0, encoders-json 17.1.0; Data Transport API 2.2.1, backend-cct 2.3.3 e runtime 2.2.6 | Apache License 2.0 nos POMs consultados. |
| `javax.inject` e `com.google.guava:listenablefuture` | Transitive | Apache License 2.0 nos metadados consultados. |
| `com.google.android.odml:image` | Transitive, 1.0.0-beta1 | O POM referencia o Contrato de Licença do Android SDK. |
| Ferramentas de build | Android Gradle Plugin 8.13.2, Kotlin Gradle Plugin 2.2.21 e Gradle Wrapper 8.13 | Kotlin e Gradle: Apache License 2.0. Aceitar e cumprir também as licenças do Android SDK exigidas pelo `sdkmanager`. |

A árvore transitive completa pode ser conferida com `.\gradlew.bat :app:dependencies --configuration debugRuntimeClasspath`. O código deste projeto está sob a [Licença MIT](./LICENSE); os termos oficiais das dependências prevalecem e esta tabela é um resumo, não aconselhamento jurídico. A licença do código do app não concede direitos sobre marcas ou ativos de terceiros, incluindo a logo.

## Referências e conteúdo

ChiaraSelect2Speak, PageVox e Readium foram referências de estudo. A busca no código e no histórico não encontrou trechos identificáveis copiados desses projetos; isso não substitui uma revisão jurídica ou de proveniência exaustiva. O wrapper Gradle é o wrapper oficial distribuído pelo Gradle. O README não inclui imagens ou capturas de tela.

## Pendências

- Criar a tela de configurações de velocidade, voz, cor de destaque e tamanho da bolinha.
- Investigar/corrigir o destaque de palavra no YouTube e validar o destaque de palavra no Chrome.
- Testar o app no Facebook.
- Investigar uma forma segura de evitar que Enviar acrescente “Mensagem” no campo vazio do WhatsApp, sem apagar texto real que coincida com a dica.
