#include "syscall_trampoline_arm64.h"

#if defined(__aarch64__)

#include "dobby.h"
#include "MemoryAllocator/NearMemoryAllocator.h"
#include "core/assembler/assembler-arm64.h"

#include <cstring>
#include <vector>

extern "C" {
extern const uint8_t npatch_svc_stub_template[];
extern const uint8_t npatch_svc_stub_fast_return[];
extern const uint8_t npatch_svc_stub_slow_return[];
extern const uint8_t npatch_svc_stub_bridge_slot[];
extern const uint8_t npatch_svc_stub_template_end[];
void npatch_svc_slow_bridge();
}

namespace lspd {

namespace {

bool EncodeRelativeBranch(uintptr_t from, uintptr_t to, uint8_t out[4]) {
    const int64_t delta = static_cast<int64_t>(to) - static_cast<int64_t>(from);
    constexpr int64_t kBranchLimit = int64_t{1} << 27;
    if ((delta & 3) != 0 || delta < -kBranchLimit || delta >= kBranchLimit) {
        return false;
    }
    zz::arm64::Assembler assembler(reinterpret_cast<void*>(from));
    assembler.b(delta);
    if (assembler.GetCodeBuffer()->GetBufferSize() != 4) {
        return false;
    }
    std::memcpy(out, assembler.GetCodeBuffer()->GetBuffer(), 4);
    return true;
}

} // namespace

bool InstallArm64SyscallStub(uintptr_t site_addr) {
    const size_t stub_size =
            static_cast<size_t>(npatch_svc_stub_template_end - npatch_svc_stub_template);
    const size_t fast_ret_off =
            static_cast<size_t>(npatch_svc_stub_fast_return - npatch_svc_stub_template);
    const size_t slow_ret_off =
            static_cast<size_t>(npatch_svc_stub_slow_return - npatch_svc_stub_template);
    const size_t bridge_slot_off =
            static_cast<size_t>(npatch_svc_stub_bridge_slot - npatch_svc_stub_template);

    constexpr size_t kSearchRange = 0x07800000;  // 120 MiB (< 128 MiB arm64 B range)
    uint8_t* raw = NearMemoryAllocator::SharedAllocator()->allocateNearExecMemory(
            static_cast<uint32_t>(stub_size + 8),
            static_cast<addr_t>(site_addr & ~uintptr_t{7}),
            kSearchRange);
    if (raw == nullptr) {
        return false;
    }

    const uintptr_t stub_addr = (reinterpret_cast<uintptr_t>(raw) + 7) & ~uintptr_t{7};
    const uintptr_t resume_addr = site_addr + 4;

    std::vector<uint8_t> stub_buf(npatch_svc_stub_template,
                                  npatch_svc_stub_template + stub_size);

    if (!EncodeRelativeBranch(stub_addr + fast_ret_off, resume_addr,
                              stub_buf.data() + fast_ret_off) ||
        !EncodeRelativeBranch(stub_addr + slow_ret_off, resume_addr,
                              stub_buf.data() + slow_ret_off)) {
        return false;
    }

    uint8_t entry_branch[4] = {};
    if (!EncodeRelativeBranch(site_addr, stub_addr, entry_branch)) {
        return false;
    }

    const uint64_t bridge_addr = reinterpret_cast<uint64_t>(&npatch_svc_slow_bridge);
    std::memcpy(stub_buf.data() + bridge_slot_off, &bridge_addr, sizeof(bridge_addr));

    if (DobbyCodePatch(reinterpret_cast<void*>(stub_addr), stub_buf.data(),
                       static_cast<uint32_t>(stub_size)) != kMemoryOperationSuccess) {
        return false;
    }
    if (DobbyCodePatch(reinterpret_cast<void*>(site_addr), entry_branch,
                       sizeof(entry_branch)) != kMemoryOperationSuccess) {
        return false;
    }
    return true;
}

} // namespace lspd

#endif // __aarch64__
