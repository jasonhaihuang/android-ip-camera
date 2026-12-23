#!/usr/bin/env python3
"""Convert the official D-FINE-N weights to the LiteRT model bundled in the app.

  uv venv -p 3.12 .venv && uv pip install -p .venv litert-torch transformers pillow
  .venv/bin/python scripts/convert-dfine.py WEIGHTS_DIR app/src/main/assets/models/dfine_n_640.tflite

WEIGHTS_DIR holds model.safetensors, config.json and preprocessor_config.json from
https://huggingface.co/ustc-community/dfine-nano-coco (Apache-2.0). Do not start from
onnx-community/dfine_n_coco-ONNX: its output was wrong when checked on 2026-12-24.

Input: 1x3x640x640 RGB in 0..1, stretched. Outputs: 300x80 class scores, 300x4 centre/size boxes.
"""
import sys

import litert_torch
import litert_torch.backend.torch_tfl  # noqa: F401  registers torch.ops.tfl
import torch
import torch.nn.functional as F
import transformers.models.d_fine.modeling_d_fine as D
from transformers import AutoConfig, DFineForObjectDetection

SIZE = 640
weights, target = sys.argv[1:3]
config = AutoConfig.from_pretrained(weights)
config.anchor_image_size = [SIZE, SIZE]
model = DFineForObjectDetection.from_pretrained(weights, config=config, attn_implementation="eager").eval()
sample = torch.rand(1, 3, SIZE, SIZE)
grid_sample = F.grid_sample
topk = torch.topk


def fast_grid_sample(v, g, mode="bilinear", padding_mode="zeros", align_corners=False):
    """Same result as grid_sample, but picks whole rows: the default lowering is 7x slower overall."""
    b, c, h, w = v.shape
    _, q, p, _ = g.shape
    flat = v.reshape(b, c, h * w).permute(0, 2, 1).reshape(b * h * w, c)
    x, y = ((g[..., 0] + 1) * w - 1) * 0.5, ((g[..., 1] + 1) * h - 1) * 0.5
    x0, y0 = torch.floor(x), torch.floor(y)
    fx, fy = x - x0, y - y0
    base = (torch.arange(b, dtype=torch.float32) * (h * w)).reshape(b, 1, 1)
    out = 0
    for dx, dy, weight in ((0, 0, (1 - fx) * (1 - fy)), (1, 0, fx * (1 - fy)), (0, 1, (1 - fx) * fy), (1, 1, fx * fy)):
        xi, yi = x0 + dx, y0 + dy
        xc, yc = xi.clamp(0, w - 1), yi.clamp(0, h - 1)
        inside = 1 - ((xi - xc).abs() + (yi - yc).abs()).clamp(0, 1)
        index = (base + yc * w + xc).reshape(-1).to(torch.int32)
        out = out + flat.index_select(0, index).reshape(b, q * p, c) * (weight * inside).reshape(b, q * p, 1)
    return out.permute(0, 2, 1).reshape(b, c, q, p)


def padded_softmax(x, dim=-1, **kw):
    """LiteRT 1.4.2 miscalculates SOFTMAX when the width (33 box bins) is not a multiple of 4:
    the same input scored a dog 72 instead of 82. Three extra bins of zero probability avoid it.
    (Spelling it out as exp/sum does not help: the converter fuses that back into SOFTMAX.)"""
    if x.shape[dim] != 33:
        return F.softmax(x, dim=dim, **kw)
    filler = torch.full((*x.shape[:-1], 3), -1e4, dtype=x.dtype)
    return F.softmax(torch.cat([x, filler], dim=-1), dim=-1)[..., :33]


# Constants at a fixed input size: record them once, then replay (their float64 maths cannot be lowered).
positions, projection = {}, []
position_forward, weighting = D.DFineSinePositionEmbedding.forward, D.weighting_function


def record_position(self, width, height, device, dtype):
    positions[id(self)] = position_forward(self, width, height, device, dtype).detach().clone()
    return positions[id(self)]


def record_weighting(*args):
    projection.append(weighting(*args).detach().clone())
    return projection[0]


D.DFineSinePositionEmbedding.forward = record_position
D.weighting_function = record_weighting
with torch.no_grad():
    expected = model(pixel_values=sample)
D.DFineSinePositionEmbedding.forward = lambda self, **_: positions[id(self)]
D.weighting_function = lambda *_: projection[0]


class Proxy:
    def __init__(self, base, **changed):
        self.__dict__.update(changed, _base=base)

    def __getattr__(self, name):
        return getattr(self._base, name)


D.F = Proxy(F, softmax=padded_softmax)
D.nn = Proxy(torch.nn, functional=Proxy(F, grid_sample=fast_grid_sample))
D.torch_compilable_check = lambda *a, **k: None


class Wrapper(torch.nn.Module):
    def __init__(self):
        super().__init__()
        self.model = model

    def forward(self, x):
        out = self.model(pixel_values=x)
        return out.logits.sigmoid(), out.pred_boxes


wrapper = Wrapper().eval()
with torch.no_grad():
    error = float((wrapper(sample)[0] - expected.logits.sigmoid()).abs().max())
print("max difference from the official model:", error)
assert error < 1e-3

busy = False


def tfl_topk(x, k, dim=-1, **kw):
    """The default lowering emits STABLEHLO_SORT, which the phone runtime lacks."""
    global busy
    if busy:
        return topk(x, k, dim=dim, **kw)
    busy = True
    try:
        values, index = torch.ops.tfl.topk_v2(x, k)
    finally:
        busy = False
    return values, index.to(torch.int64)


torch.topk = torch.Tensor.topk = tfl_topk
litert_torch.convert(wrapper, (sample,)).export(target)
print("wrote", target)
