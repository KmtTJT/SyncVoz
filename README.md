# Leitor de Voz para Android

Aplicativo nativo em Kotlin. O texto será processado no aparelho; o projeto não envia texto lido para servidores.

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

Aceite as licenças solicitadas. O wrapper do projeto baixa o Gradle 8.13 e as dependências na primeira compilação; é necessária conexão à internet para essa etapa. O OCR usa o modelo bundled do ML Kit e funciona offline durante o uso do app.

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
- Se a árvore não fornecer texto, no Android 11 ou mais recente o serviço captura a tela e usa o reconhecedor bundled do ML Kit (script latino, incluindo português) localmente. A imagem é mantida somente em memória, não é salva nem enviada; os limites das palavras reconhecidas também são guardados.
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
- Se a árvore de acessibilidade sinaliza `isShowingHintText` e o texto corresponde a `hintText`, o campo é tratado como vazio antes de acrescentar. Se o sinal for falso e o texto real for igual à dica, o conteúdo é preservado para evitar apagar texto legítimo; essa situação é ambígua quando o app não sinaliza corretamente. Builds de depuração registram pacote/classe, presença da dica e estados booleanos/comprimento, sem texto, para diagnosticar diferenças entre apps.
- A caixa abre compacta, cresce até cerca de 40% da tela e depois rola por dentro; o botão do cabeçalho alterna para um tamanho ampliado de até cerca de 75%. Durante o ditado, o fim do texto fica visível; “Ouvir” começa no início e acompanha a palavra. A caixa se reposiciona acima do teclado e evita o campo externo focado quando ele é detectado ao abrir. O puxador ainda permite movê-la e toques fora continuam chegando ao app de baixo.
- Desativar a Acessibilidade encerra leitura e ditado, remove as camadas, fecha o reconhecimento de voz e libera TTS e ML Kit. O app não inicia serviço em primeiro plano nem notificação fixa.
- Em builds de depuração, o log `LeitorOCRGeometry` registra blocos e linhas detectados, incluindo o texto OCR, limites e quais linhas foram selecionadas. Esses dados ficam no log local do aparelho e podem conter texto visível na tela.

Se o aparelho não tiver uma voz pt-BR offline instalada, baixe uma nas configurações de texto para fala do Android.

## Pendências

- Criar a tela de configurações de velocidade, voz, cor de destaque e tamanho da bolinha.
- Investigar/corrigir o destaque de palavra no YouTube e validar o destaque de palavra no Chrome.
- Testar o app no Facebook.
- Investigar uma forma segura de evitar que Enviar acrescente “Mensagem” no campo vazio do WhatsApp, sem apagar texto real que coincida com a dica.
