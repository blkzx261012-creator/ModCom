# ModCom (v0.1)

Analisa e otimiza mods, add-ons e shaders do Minecraft Bedrock pra rodar melhor no seu aparelho.

## O que faz
- **Análise:** lê `manifest.json`, JSON, scripts (.js) e texturas. Aponta erros que impedem importar e riscos de travamento (setInterval sem clear, while(true), runInterval com 0/1 tick, textura grande, pacote pesado).
- **Otimização:** reduz PNG acima do limite do aparelho e compacta JSON. Salva um `.mcpack` novo em `Android/data/com.modcom/files/`.
- **Aparelhos:** Poco X5 5G, Redmi Note 14 4G, Samsung Galaxy A15. O limite de textura considera a RAM real.

## Limites
- Shader Bedrock (`.material.bin`) é compilado: dá pra medir, não editar o código.
- Análise é heurística por texto: não executa o código do add-on.
- Edição de linha de código de script: ainda não entrou nesta versão.
- Packs aninhados (.mcaddon com vários .mcpack) são analisados, mas a otimização sai com a estrutura de pastas. Teste no jogo.
- Compactar JSON reordena as chaves. Não muda o comportamento, mas se der problema, desativa essa parte.
- Mesclar mods: fora do escopo por enquanto.

## Gerar o APK
Pelo GitHub Actions: o workflow `.github/workflows/build.yml` compila e gera o artifact `ModCom-APK`.
