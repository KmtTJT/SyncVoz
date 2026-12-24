# Leitor de Voz para Android

Aplicativo nativo em Kotlin. O texto será processado no aparelho; o projeto não envia texto lido para servidores.

## Requisitos

- JDK 17
- Android SDK com platform-tools, Android 36 e Build Tools 36.1.0
- Celular Android com depuração USB para os testes reais

## Compilar

No PowerShell, ajuste `JAVA_HOME` para a pasta onde o JDK 17 está instalado e execute:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot'
.\gradlew.bat assembleDebug
```

O APK de depuração será gerado em `app\build\outputs\apk\debug\app-debug.apk`.

## Acessibilidade e privacidade

- **Sobreposição:** necessária para exibir a bolinha sobre outros apps.
- **Acessibilidade:** ativada manualmente pelo usuário nas configurações do Android. Ao tocar no alto-falante da bolinha, uma camada captura o próximo toque e consulta primeiro o texto que o app aberto disponibiliza na árvore de acessibilidade. Não é usada exploração por toque.
- Se a árvore não fornecer texto, no Android 11 ou mais recente o serviço captura a tela e usa o reconhecedor bundled do ML Kit (script latino, incluindo português) localmente. A imagem é mantida somente em memória, não é salva nem enviada; os limites das palavras reconhecidas também são guardados.
- Apps que bloqueiam a captura podem não permitir o OCR; o app informa quando o Android recusa a captura. O ponto inicial por acessibilidade usa coordenadas de caracteres quando disponíveis; caso contrário, estima a linha pela altura do bloco e informa o método na tela do app.
- Após a seleção, uma prévia das primeiras palavras, o método usado e um contorno do elemento aparecem por 5 segundos. Se não houver texto acessível, aparece “Nenhum texto encontrado aqui”.
- Quando a árvore de acessibilidade encontra texto, a leitura pt-BR começa normalmente. O OCR é usado somente como fallback e também inicia a leitura quando encontra texto; os limites das palavras ficam disponíveis para o destaque.
- A mensagem de teste fica visível por 5 segundos e informa se o texto veio da árvore ou do OCR. Se a captura falhar, mostra o código de erro retornado pelo Android.
- Durante a leitura, a frase atual recebe destaque verde claro; o destaque é escondido ao rolar para não ficar sobre o texto errado.
- O botão de microfone abre uma caixa editável e usa `SpeechRecognizer` em pt-BR. A permissão de microfone só é solicitada quando a pessoa toca no botão; o áudio não é gravado pelo app. O serviço de reconhecimento escolhido pelo Android (que pode ser o Google) pode enviar áudio pela internet, conforme a política desse serviço.
- Os resultados parciais aparecem enquanto a pessoa fala. A escuta reinicia quando o reconhecedor termina uma rodada; ao encerrar, conserva o último parcial se o resultado final estiver ausente ou mais curto. Para ao tocar novamente, ao trocar de app ou após 45 segundos sem fala. Os códigos/nomes de erro são registrados no log local `LeitorSpeech`, sem texto reconhecido.
- O botão “Ouvir” lê o texto da caixa; a frase é marcada em verde claro e `onRangeStart` marca a palavra atual quando a voz oferece essa posição.
- O botão “Enviar” acrescenta o texto ao campo de entrada focado do app aberto usando `ACTION_SET_TEXT`. Não toca em “pesquisar”, “enviar” ou ações equivalentes, não altera campos de senha e informa se nenhum campo estiver focado ou se o app bloquear a alteração. Não usa área de transferência.
- A caixa abre compacta, expande em altura conforme o texto cresce e pode ser movida verticalmente pelo puxador no cabeçalho. Toques fora da caixa continuam chegando ao app de baixo.
- Desativar a Acessibilidade encerra leitura e ditado, remove as camadas, fecha o reconhecimento de voz e libera TTS e ML Kit. O app não inicia serviço em primeiro plano nem notificação fixa.
- Em builds de depuração, o log `LeitorOCRGeometry` registra blocos e linhas detectados, incluindo o texto OCR, limites e quais linhas foram selecionadas. Esses dados ficam no log local do aparelho e podem conter texto visível na tela.

Se o aparelho não tiver uma voz pt-BR offline instalada, baixe uma nas configurações de texto para fala do Android.
