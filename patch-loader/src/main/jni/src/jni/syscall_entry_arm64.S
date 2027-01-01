#if defined(__aarch64__)

.text
.align 4

.global npatch_svc_stub_template
.hidden npatch_svc_stub_template
.global npatch_svc_stub_fast_return
.hidden npatch_svc_stub_fast_return
.global npatch_svc_stub_slow_return
.hidden npatch_svc_stub_slow_return
.global npatch_svc_stub_bridge_slot
.hidden npatch_svc_stub_bridge_slot
.global npatch_svc_stub_template_end
.hidden npatch_svc_stub_template_end

// Per-site near-branch stub template (80 bytes).
// Preserves x0-x30 (including x16, x17, x18), q0-q31, NZCV, and SP across inline svc #0.
npatch_svc_stub_template:
    stp  x16, x17, [sp, #-16]!
    mrs  x16, nzcv
    cmp  x8, #56
    b.eq .Lnpatch_svc_slow
    cmp  x8, #437
    b.eq .Lnpatch_svc_slow
    msr  nzcv, x16
    ldp  x16, x17, [sp], #16
    svc  #0
npatch_svc_stub_fast_return:
    nop

.Lnpatch_svc_slow:
    stp  x16, x30, [sp, #-16]!
    ldr  x17, npatch_svc_stub_bridge_slot
    blr  x17
    ldp  x16, x30, [sp], #16
    msr  nzcv, x16
    ldp  x16, x17, [sp], #16
npatch_svc_stub_slow_return:
    nop
    nop

.align 3
npatch_svc_stub_bridge_slot:
    .quad 0
npatch_svc_stub_template_end:

// Shared slow-path bridge for openat (56) and openat2 (437).
// Saves full caller GPR + SIMD context, resolves effective pathname via C helper,
// executes svc #0, and restores original x1 along with all other registers.
.align 4
.global npatch_svc_slow_bridge
.hidden npatch_svc_slow_bridge
.type npatch_svc_slow_bridge, %function
npatch_svc_slow_bridge:
    hint #34
    stp  x1, x30, [sp, #-16]!
    sub  sp, sp, #0x2e0

    stp  x0,  x1,  [sp, #0x00]
    stp  x2,  x3,  [sp, #0x10]
    stp  x4,  x5,  [sp, #0x20]
    stp  x6,  x7,  [sp, #0x30]
    stp  x8,  x9,  [sp, #0x40]
    stp  x10, x11, [sp, #0x50]
    stp  x12, x13, [sp, #0x60]
    stp  x14, x15, [sp, #0x70]
    stp  x18, x19, [sp, #0x80]
    stp  x20, x21, [sp, #0x90]
    stp  x22, x23, [sp, #0xa0]
    stp  x24, x25, [sp, #0xb0]
    stp  x26, x27, [sp, #0xc0]
    stp  x28, x29, [sp, #0xd0]

    stp  q0,  q1,  [sp, #0xe0]
    stp  q2,  q3,  [sp, #0x100]
    stp  q4,  q5,  [sp, #0x120]
    stp  q6,  q7,  [sp, #0x140]
    stp  q8,  q9,  [sp, #0x160]
    stp  q10, q11, [sp, #0x180]
    stp  q12, q13, [sp, #0x1a0]
    stp  q14, q15, [sp, #0x1c0]
    stp  q16, q17, [sp, #0x1e0]
    stp  q18, q19, [sp, #0x200]
    stp  q20, q21, [sp, #0x220]
    stp  q22, q23, [sp, #0x240]
    stp  q24, q25, [sp, #0x260]
    stp  q26, q27, [sp, #0x280]
    stp  q28, q29, [sp, #0x2a0]
    stp  q30, q31, [sp, #0x2c0]

    mov  x0, x8
    bl   npatch_resolve_svc_path
    str  x0, [sp, #0x08]

    ldp  q0,  q1,  [sp, #0xe0]
    ldp  q2,  q3,  [sp, #0x100]
    ldp  q4,  q5,  [sp, #0x120]
    ldp  q6,  q7,  [sp, #0x140]
    ldp  q8,  q9,  [sp, #0x160]
    ldp  q10, q11, [sp, #0x180]
    ldp  q12, q13, [sp, #0x1a0]
    ldp  q14, q15, [sp, #0x1c0]
    ldp  q16, q17, [sp, #0x1e0]
    ldp  q18, q19, [sp, #0x200]
    ldp  q20, q21, [sp, #0x220]
    ldp  q22, q23, [sp, #0x240]
    ldp  q24, q25, [sp, #0x260]
    ldp  q26, q27, [sp, #0x280]
    ldp  q28, q29, [sp, #0x2a0]
    ldp  q30, q31, [sp, #0x2c0]

    ldp  x0,  x1,  [sp, #0x00]
    ldp  x2,  x3,  [sp, #0x10]
    ldp  x4,  x5,  [sp, #0x20]
    ldp  x6,  x7,  [sp, #0x30]
    ldp  x8,  x9,  [sp, #0x40]
    ldp  x10, x11, [sp, #0x50]
    ldp  x12, x13, [sp, #0x60]
    ldp  x14, x15, [sp, #0x70]
    ldp  x18, x19, [sp, #0x80]
    ldp  x20, x21, [sp, #0x90]
    ldp  x22, x23, [sp, #0xa0]
    ldp  x24, x25, [sp, #0xb0]
    ldp  x26, x27, [sp, #0xc0]
    ldp  x28, x29, [sp, #0xd0]

    add  sp, sp, #0x2e0
    svc  #0
    ldp  x1, x30, [sp], #16
    ret
.size npatch_svc_slow_bridge, . - npatch_svc_slow_bridge

#endif
