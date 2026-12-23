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
- Em builds de depuração, o log `LeitorOCRGeometry` registra blocos e linhas detectados, incluindo o texto OCR, limites e quais linhas foram selecionadas. Esses dados ficam no log local do aparelho e podem conter texto visível na tela.

Se o aparelho não tiver uma voz pt-BR offline instalada, baixe uma nas configurações de texto para fala do Android.
