# Estado do projeto

## Funcionando e testado no celular

- Bolinha flutuante com botões de microfone e alto-falante, expansível e arrastável.
- Leitura em voz alta que continua quando a tela é rolada.
- Seleção de texto pela árvore de acessibilidade no Chrome.
- OCR local com ML Kit bundled nos comentários do YouTube e no Internet Archive.
- A mensagem de seleção identifica o método usado. O texto reconhecido e o método OCR foram conferidos no YouTube e no Internet Archive.
- O contorno do bloco OCR agora cobre a primeira até a última linha no YouTube; os contornos azuis de teste também ficaram alinhados com as palavras.
- O destaque verde claro acompanha a frase falada no Chrome e no YouTube e some ao parar a leitura.

## Funcionando e confirmado no teste mais recente

- O destaque some quando a tela rola, enquanto a voz continua.
- No comentário do YouTube que falhava, o OCR passou a ler a primeira letra e também a frase curta seguinte.
- A junção do OCR reúne fragmentos próximos da mesma linha e linhas seguintes alinhadas, com espaçamento curto. Ela interrompe em rótulos de controles, horários, curtidas e linhas que parecem nomes de usuário.
- A caixinha abre compacta, cresce verticalmente com o texto e pode ser movida para cima/baixo pelo puxador; os toques fora continuam chegando ao app. Ajuste visual testado e aprovado no celular, sem mudanças nas funções dos três botões. Este ponto foi salvo no commit desta etapa.

## Destaque de palavra: teste parcial no celular

- `onRangeStart` localiza a palavra dentro do trecho falado e desenha o destaque verde escuro sobre a frase clara durante a leitura da tela.
- Para texto da árvore de acessibilidade, reutiliza as caixas por caractere já coletadas. Para OCR, reutiliza os intervalos e caixas das palavras construídos ao juntar as linhas, preservando offsets no mesmo texto normalizado enviado ao TTS.
- Se não há caixas completas de caracteres ou palavra OCR correspondente, nenhuma caixa de palavra é desenhada e o destaque da frase permanece.
- A camada mantém os retângulos da frase e atualiza os da palavra separadamente para reduzir piscadas; palavra e frase somem ao parar, terminar ou rolar a tela. Não há captura nova por evento de palavra.
- O usuário confirmou que o destaque da palavra funcionou no Instagram, TikTok e WhatsApp. No YouTube, o destaque da palavra ainda não funciona; investigar e corrigir separadamente. Não há relato de teste no Chrome.
- A implementação foi compilada e instalada no celular. O realce desta etapa foi salvo em commit; teste e eventual correção do YouTube continuam pendentes.

## Implementado; aguarda teste funcional

- A caixa pequena e editável do microfone usa `SpeechRecognizer` com idioma `pt-BR`. A permissão é pedida após tocar no microfone e explicar o uso.
- A caixa não persiste áudio nem texto. O reconhecedor selecionado pelo Android pode enviar áudio pela internet (por exemplo, ao Google); o app não controla a rede usada por esse provedor.
- O botão “Ouvir” lê o texto da caixa. A frase recebe destaque verde claro e `onRangeStart` marca a palavra, quando disponível. Se o TTS não der posição de palavra, fica apenas o destaque da frase.
- O botão “Enviar” usa `ACTION_SET_TEXT` no campo de entrada focado de outro app e acrescenta o texto ditado ao que já havia. Não envia formulários ou pesquisas; não aceita campos de senha e informa se o campo não estiver focado ou se o app bloquear a alteração. Não usa a área de transferência.
- Correção parcial compilada e testada: YouTube, Instagram, TikTok e Chrome inserem somente o ditado nos campos vazios com dica; texto já digitado é preservado e recebe o acréscimo. Texto real igual à dica também foi preservado quando `isShowingHintText` era falso.
- WhatsApp ainda prefixou o campo vazio com “Mensagem”; esse app segue sem solução confirmada. A build debug atual registra pacote/classe, presença da dica e indicadores booleanos/comprimento, sem conteúdo, em cada envio. Após a reprodução mais recente não apareceu registro `LeitorDitado`; o filtro do ADB foi validado, então o estado do nó do WhatsApp ainda não foi observado.
- A lógica usa `isShowingHintText` e compara `text`/`hintText`. Quando `isShowingHintText` é falso, preserva texto igual à dica para não apagar conteúdo legítimo; se um app usar a dica como texto sem marcar o estado, há ambiguidade e o app pode continuar sem solução até outro sinal seguro.
- `assembleDebug` passou e a build com diagnóstico ampliado foi instalada. YouTube, Instagram, TikTok, Chrome e os testes de texto existente/igual à dica passaram conforme o relato; WhatsApp continua pendente.
- Os resultados parciais são exibidos durante a fala. Cada rodada do reconhecedor encerra salvando o melhor resultado e reinicia enquanto a pessoa não tocar no microfone para parar. O resultado parcial é usado se o final não vier ou for menor, para reduzir cortes no fim da fala.
- O reconhecedor tem limite de cerca de 45 segundos sem atividade de fala; os parâmetros de silêncio do Android foram aumentados para 8 e 4 segundos, mas o provedor pode ignorá-los. A sessão também para ao trocar de app ou desligar a Acessibilidade.
- Códigos e nomes de erros do reconhecedor são escritos em `LeitorSpeech`, sem registrar o texto reconhecido. O logcat verificado após instalar está sem erros; é necessário exercitar o ditado para saber se aparecem `ERROR_NO_MATCH` ou `ERROR_SPEECH_TIMEOUT`.
- Ao desligar o serviço de Acessibilidade, o código cancela o ditado, fecha a caixa, para leitura, invalida callbacks pendentes, encerra o TTS e o ML Kit, remove camadas e para a bolinha. Não foi adicionado serviço em primeiro plano nem notificação fixa.
- Build `assembleDebug` passou e esta versão com Enviar e escuta contínua foi instalada. As novas funções ainda aguardam teste manual no celular.
- Teste temporário via ADB: desativei apenas a entrada do Leitor de Voz e restaurei a configuração original. Não havia serviço ativo do pacote depois de desativar, mas o processo continuou listado após 15 segundos. O Android pode manter processos ociosos em cache; não adicionei encerramento forçado do processo, pois isso também fecha qualquer tela do app aberta.

## Ainda falta ou precisa de validação

- Corrigir e testar o destaque de palavra no YouTube. Testar também no Chrome e validar o fallback para frase sozinha em app sem coordenadas de caracteres, além do desaparecimento ao parar, terminar e rolar.
- O microfone tem ícone e muda de cor enquanto escuta; um ícone dedicado de “parar” ainda não foi criado.
- Configurações de velocidade, voz, cor e tamanho da bolinha ainda faltam.
- A causa e o código de erro de captura do YouTube não foram observados: os testes mais recentes não tiveram falha de captura.

## Diagnóstico desta etapa

- A build de depuração registra em `LeitorOCRGeometry` os tamanhos da captura/display, a posição e tamanho da camada, o texto e as caixas dos blocos e linhas OCR, as linhas selecionadas e as caixas das palavras. O texto pode conter conteúdo visível na tela e fica somente no log local do aparelho.
- O diagnóstico antigo da árvore `LeitorA11yTree` foi removido após o OCR ser confirmado funcionando.
- A conversão das caixas OCR para as coordenadas do display e da camada foi testada e confirmada no YouTube.
- Os contornos azuis de teste foram removidos; a build atual combina destaque de frase e palavra durante a leitura da tela.
- O ADB confirmou que não há serviço ativo do Leitor de Voz após desativar a Acessibilidade. O processo permaneceu no sistema como processo ocioso mesmo depois de 15 segundos; a configuração anterior foi restaurada.
- A compilação `assembleDebug` passou e o APK com destaque de palavra foi instalado. O teste do usuário confirmou Instagram, TikTok e WhatsApp; YouTube falhou para palavra.

## Para testar

1. Em campos vazios com dica no YouTube, Instagram e Chrome, toque em “Enviar”; deve inserir só o ditado, sem acrescentar a frase da dica nem iniciar pesquisa.
2. Em um campo com texto real, confirme que o ditado é acrescentado ao texto existente. Se o texto real for exatamente igual à dica, confirme que também é preservado e acrescido.
3. Toque em “Enviar” sem selecionar campo e confirme a mensagem “Toque primeiro no campo de texto”. Repita em campo de senha; o texto não deve ser inserido.
4. Dite “fala com nós tiozão” e confira se o texto parcial aparece e se a palavra final não é cortada. Espere o reconhecedor pausar e confirme que a escuta reinicia sem apagar o trecho anterior.
5. Deixe 45 segundos sem falar; confirme que a escuta para. Toque no microfone durante uma rodada; o último parcial deve permanecer.
6. Mude de app e desligue a Acessibilidade para confirmar que a escuta para. Em caso de falha, recolha `adb logcat -d -s LeitorSpeech` para ver os códigos (por exemplo `ERROR_NO_MATCH` ou `ERROR_SPEECH_TIMEOUT`), sem incluir texto ditado.
7. No YouTube, selecione e leia texto e valide a correção do destaque da palavra; confira também no Chrome. O Instagram, TikTok e WhatsApp já foram confirmados pelo usuário. Verifique que a marca suma ao parar, terminar ou rolar.

## Regras para mudanças futuras

- Não remover nem reescrever o fallback de OCR nem a seleção por acessibilidade sem pedido explícito.
- Mudar somente o necessário e avançar em passos pequenos.
- Compilar e pedir teste no celular depois de cada mudança.
- Ler este arquivo no começo de cada tarefa e atualizá-lo ao final, incluindo o que foi testado e o que falta.
