# Estado do projeto

## Funcionando e testado no celular

- Bolinha flutuante com botões de microfone e alto-falante, expansível e arrastável.
- Leitura em voz alta que continua quando a tela é rolada.
- Seleção de texto pela árvore de acessibilidade no Chrome.
- OCR local com ML Kit bundled nos comentários do YouTube e no Internet Archive.
- A mensagem de seleção identifica o método usado. O texto reconhecido e o método OCR foram conferidos no YouTube e no Internet Archive.
- O contorno do bloco OCR agora cobre a primeira até a última linha no YouTube; os contornos azuis de teste também ficaram alinhados com as palavras.

## Ainda não funciona ou falta

- Falta o destaque da frase durante a leitura e, depois, o destaque da palavra atual.
- A função do microfone e o ícone associado ainda estão pendentes.
- A causa e o código de erro de captura do YouTube não foram observados: os testes mais recentes não tiveram falha de captura.

## Diagnóstico desta etapa

- As builds de depuração registram em `LeitorOCRGeometry` os tamanhos da captura/display, a posição e tamanho da camada, e as caixas OCR do bloco, linhas e palavras. O texto reconhecido não é escrito nesse log.
- O diagnóstico antigo da árvore `LeitorA11yTree` foi removido após o OCR ser confirmado funcionando.
- A conversão das caixas OCR para as coordenadas do display e da camada foi testada e confirmada no YouTube.

## Regras para mudanças futuras

- Não remover nem reescrever o fallback de OCR nem a seleção por acessibilidade sem pedido explícito.
- Mudar somente o necessário e avançar em passos pequenos.
- Compilar e pedir teste no celular depois de cada mudança.
- Ler este arquivo no começo de cada tarefa e atualizá-lo ao final, incluindo o que foi testado e o que falta.
