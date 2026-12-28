# CMP stock artwork

Created with the built-in image_gen tool. These are generated fallback illustrations, not real album covers or downloaded stock photos. Real embedded/MediaStore album artwork takes priority.

Project source assets: artwork/atlases/{flux,prism,tape,orbit}.png.
Packaged assets: app/src/main/assets/stock/{flux,prism,tape,orbit}/{0..8}.jpg.
Each atlas is sliced mechanically into nine 418×418 JPEGs at quality 88 by tools/prepare-stock.ps1. No originals are modified.

Final prompt template:

Use case: stylized-concept. Asset type: one production-ready texture atlas for offline music player fallback cover artwork. Create ONE square image, exactly 3 columns by 3 rows of equally sized square images, edge-to-edge with NO gutters, NO borders, NO labels, NO text, NO logos. Nine different carefully composed album-cover-like stock illustrations/photographs, one independent subject per tile. Do not span subjects across tiles. Each tile fills its cell completely and is individually crop-ready. Theme {name}: {style} No music notes, no UI, no typography. Make each cell visually distinct and polished.

Prompt styles:

- flux: sage, moss, warm cream, charcoal. Editorial nature photography: misty mountains, fern macro, ocean at dusk, forest canopy, sand dunes, moon through clouds, alpine lake, stone textures, abstract botanical shadows. Quiet, refined natural light.
- prism: icy cyan, navy, pearl. Photographic abstract glass sculptures and atmospheric scenes: refracted prism, rain on a night window, translucent folded glass, blue ice cave, liquid ripple, crystalline macro, ocean reflections, frosted glass orb, architecture through fog. Tactile and elegant.
- tape: warm amber, olive, black, faded cream. Analog film photography: empty night street, cassette mechanism macro without writing, sunlit brutalist stairs, coastal highway, desert dusk, vintage speaker texture, amber city reflections, mountain road, shadow on concrete. Restrained grain, cinematic.
- orbit: silver chrome, lilac, midnight black. Sculptural Y2K inspired still-life and cosmic photography: liquid chrome loop, lavender planet, metallic folded fabric, lunar surface, iridescent sculpture, abstract satellite geometry, pearl orb, silver ripple, dark star field. Sophisticated, uncluttered.
