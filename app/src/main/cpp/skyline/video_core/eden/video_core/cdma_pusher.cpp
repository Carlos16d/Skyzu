// SPDX-License-Identifier: GPL-2.0-or-later
// Adapter: no port do Skyline o CDmaPusher não roda thread própria.
// O path de comandos é o do Skyline (soc/host1x/classes/nvdec.cpp),
// que chama Nvdec::ProcessMethod / Vic::ProcessMethod diretamente.
// Só satisfaz o linker (construtor, destrutor, typeinfo).
#include "video_core/cdma_pusher.h"
#include "video_core/host1x/host1x.h"

namespace Tegra {

CDmaPusher::CDmaPusher(Host1x::Host1x& host1x_, s32 id)
    : host1x{host1x_}
    , current_class{ChClassId(id)} {}

CDmaPusher::~CDmaPusher() = default;

} // namespace Tegra
