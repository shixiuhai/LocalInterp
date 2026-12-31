#!/usr/bin/env python3
"""Convert an HPLT/Marian .npz translation model to quantized ONNX for LocalInterp.

Usage (needs torch, transformers, onnx, onnxruntime, sentencepiece, pyyaml):
  python3 scripts/convert_marian_to_onnx.py \
      --src /path/to/hplt/uz-en --out models/opus/uz-en

Expected inputs in --src: model.npz, model.X.vocab (SentencePiece TSV) and model.X.spm.
Writes encoder_model_quantized.onnx, decoder_model_quantized.onnx and tokenizer.json.
The decoder's tied lm_head weight is deduplicated by rewiring it to a Transpose of the shared
embedding (saves ~33 MB per direction); this script was used for HPLT uz-en and en-uz.
"""
import argparse
import json
import os

import numpy as np
import onnx
import torch
from onnx import helper
from onnxruntime.quantization import QuantType, quantize_dynamic
from transformers import MarianConfig, MarianMTModel
from transformers.models.marian.convert_marian_to_pytorch import (
    BART_CONVERTER, BIAS_KEY, CONFIG_KEY, add_emb_entries, cast_marian_config, load_layers_,
)


def build_tokenizer(vocab_path: str, out_path: str) -> None:
    rows = []
    with open(vocab_path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line:
                continue
            parts = line.split("\t")
            score = float(parts[1]) if len(parts) > 1 and parts[1] not in ("", "0") else 0.0
            rows.append([parts[0], score])
    assert len(rows) == 64000, len(rows)
    rows.append(["<pad>", 0.0])
    data = {
        "version": "1.0", "truncation": None, "padding": None,
        "added_tokens": [
            {"id": 0, "special": True, "content": "</s>", "single_word": False, "lstrip": False, "rstrip": False, "normalized": False},
            {"id": 1, "special": True, "content": "<unk>", "single_word": False, "lstrip": False, "rstrip": False, "normalized": False},
            {"id": 64000, "special": True, "content": "<pad>", "single_word": False, "lstrip": False, "rstrip": False, "normalized": False},
        ],
        "normalizer": {"type": "Precompiled", "precompiled_charsmap": None},
        "pre_tokenizer": {"type": "Sequence", "pretokenizers": [
            {"type": "WhitespaceSplit"},
            {"type": "Metaspace", "replacement": "▁", "add_prefix_space": True},
        ]},
        "post_processor": {"type": "TemplateProcessing", "single": [
            {"Sequence": {"id": "A", "type_id": 0}}, {"SpecialToken": {"id": "</s>", "type_id": 0}},
        ], "pair": [], "special_tokens": {"</s>": {"id": "</s>", "ids": [0], "tokens": ["</s>"]}}},
        "decoder": {"type": "Metaspace", "replacement": "▁", "add_prefix_space": True},
        "model": {"type": "Unigram", "unk_id": 1, "vocab": rows},
    }
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
    print("tokenizer:", out_path, len(rows), "tokens")


def build_model(src_dir: str) -> tuple:
    sd = np.load(os.path.join(src_dir, "model.npz"))
    raw = "".join(chr(x) for x in sd[CONFIG_KEY])
    import yaml
    y = yaml.load(raw[:-1], Loader=yaml.BaseLoader)
    cfg = {k: (True if v == "true" else False if v == "false" else int(v) if str(v).lstrip("-").isdigit() else v)
           for k, v in y.items()}
    vocab_size = int(cfg["dim-vocabs"][0])
    state = dict(sd)
    wemb, final_bias = add_emb_entries(state["Wemb"], state[BIAS_KEY], 1)
    pad_id = wemb.shape[0] - 1
    hf = MarianConfig(
        vocab_size=vocab_size + 1, decoder_vocab_size=vocab_size + 1,
        share_encoder_decoder_embeddings=True,
        decoder_layers=cfg["dec-depth"], encoder_layers=cfg["enc-depth"],
        decoder_attention_heads=cfg["transformer-heads"], encoder_attention_heads=cfg["transformer-heads"],
        decoder_ffn_dim=cfg["transformer-dim-ffn"], encoder_ffn_dim=cfg["transformer-dim-ffn"],
        d_model=cfg["dim-emb"], activation_function=cfg["transformer-ffn-activation"],
        pad_token_id=pad_id, eos_token_id=0, forced_eos_token_id=0, bos_token_id=0,
        max_position_embeddings=cfg["dim-emb"], scale_embedding=True, normalize_embedding=False,
        static_position_embeddings=not cfg["transformer-train-position-embeddings"],
        tie_word_embeddings=True, dropout=0.1, num_beams=4, decoder_start_token_id=pad_id,
        bad_words_ids=[[pad_id]], max_length=512,
    )
    model = MarianMTModel(hf)
    load_layers_(model.model.encoder.layers, state, BART_CONVERTER)
    load_layers_(model.model.decoder.layers, state, BART_CONVERTER, is_decoder=True)
    with torch.no_grad():
        model.model.shared.weight.copy_(torch.FloatTensor(wemb))
        model.final_logits_bias.copy_(torch.FloatTensor(final_bias))
    model.model.encoder.embed_tokens = model.model.decoder.embed_tokens = model.model.shared
    model.tie_weights()
    model.eval()
    return model, pad_id, vocab_size


def export_onnx(model, pad_id: int, out_dir: str) -> None:
    class Enc(torch.nn.Module):
        def __init__(self, m):
            super().__init__()
            self.m = m

        def forward(self, input_ids, attention_mask):
            return self.m.model.encoder(input_ids=input_ids, attention_mask=attention_mask).last_hidden_state

    class Dec(torch.nn.Module):
        def __init__(self, m):
            super().__init__()
            self.m = m

        def forward(self, input_ids, encoder_hidden_states, encoder_attention_mask):
            o = self.m.model.decoder(input_ids=input_ids, encoder_hidden_states=encoder_hidden_states,
                                     encoder_attention_mask=encoder_attention_mask)
            return self.m.lm_head(o.last_hidden_state) + self.m.final_logits_bias

    enc, dec = Enc(model).eval(), Dec(model).eval()
    ids = torch.tensor([[2, 3, 4, 0]], dtype=torch.long)
    mask = torch.ones_like(ids)
    with torch.no_grad():
        hidden = enc(ids, mask)
        torch.onnx.export(enc, (ids, mask), os.path.join(out_dir, "encoder_model.onnx"),
                          input_names=["input_ids", "attention_mask"], output_names=["last_hidden_state"],
                          dynamic_axes={"input_ids": {1: "seq"}, "attention_mask": {1: "seq"},
                                        "last_hidden_state": {1: "seq"}}, opset_version=17)
        dinc = torch.tensor([[pad_id]], dtype=torch.long)
        torch.onnx.export(dec, (dinc, hidden, mask), os.path.join(out_dir, "decoder_model.onnx"),
                          input_names=["input_ids", "encoder_hidden_states", "encoder_attention_mask"],
                          output_names=["logits"],
                          dynamic_axes={"input_ids": {1: "dec"}, "encoder_hidden_states": {1: "seq"},
                                        "encoder_attention_mask": {1: "seq"}, "logits": {1: "dec"}},
                          opset_version=17)
    for kind in ("encoder_model", "decoder_model"):
        quantize_dynamic(os.path.join(out_dir, kind + ".onnx"),
                         os.path.join(out_dir, kind + "_quantized.onnx"), weight_type=QuantType.QInt8)
    os.remove(os.path.join(out_dir, "encoder_model.onnx"))
    os.remove(os.path.join(out_dir, "decoder_model.onnx"))


def dedupe_lm_head(path: str) -> None:
    """Replace the duplicated quantized lm_head weight with Transpose(shared embedding)."""
    m = onnx.load(path)
    g = m.graph
    init_names = {i.name for i in g.initializer}
    add_node = next(n for n in g.node if n.op_type == "Add" and list(n.output) == ["logits"])
    old_lm_out = add_node.input[0]
    chain = {n.name for n in g.node if n.name.startswith("/lm_head/")}
    dql_outputs = {o for d in g.node if d.op_type == "DynamicQuantizeLinear" for o in d.output}
    for n in g.node:
        if n.name in chain:
            for inp in n.input:
                if inp in dql_outputs:
                    d = next(x for x in g.node if inp in x.output)
                    if d.op_type == "DynamicQuantizeLinear":
                        chain.add(d.name)
    hidden = next(n.input[0] for n in g.node if n.name in chain and n.op_type == "DynamicQuantizeLinear")
    shared_q = next(i.name for i in g.initializer if i.name.endswith("shared.weight_quantized"))
    shared_scale = next(i.name for i in g.initializer if i.name.endswith("shared.weight_scale"))
    shared_zp = next(i.name for i in g.initializer if i.name.endswith("shared.weight_zero_point"))
    removed = set()
    for n in g.node:
        if n.name in chain:
            for inp in n.input:
                if inp in init_names and inp not in (shared_q, shared_scale, shared_zp):
                    removed.add(inp)
    t_out = shared_q + "__T"
    dq_out = shared_q + "__T_f32"
    new_nodes = []
    for n in g.node:
        if n.name in chain:
            continue
        if n is add_node:
            new_nodes.append(helper.make_node("Transpose", [shared_q], [t_out], name="/lm_head/Transpose_shared", perm=[1, 0]))
            new_nodes.append(helper.make_node("DequantizeLinear", [t_out, shared_scale, shared_zp], [dq_out], name="/lm_head/DequantizeLinear_shared"))
            new_nodes.append(helper.make_node("MatMul", [hidden, dq_out], [old_lm_out], name="/lm_head/MatMul"))
        new_nodes.append(n)
    del g.node[:]
    g.node.extend(new_nodes)
    inits = [i for i in g.initializer if i.name not in removed]
    del g.initializer[:]
    g.initializer.extend(inits)
    onnx.checker.check_model(m)
    onnx.save(m, path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--src", required=True)
    ap.add_argument("--out", required=True)
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)
    vocab = next(f for f in os.listdir(args.src) if f.endswith(".vocab"))
    build_tokenizer(os.path.join(args.src, vocab), os.path.join(args.out, "tokenizer.json"))
    model, pad_id, _ = build_model(args.src)
    export_onnx(model, pad_id, args.out)
    dedupe_lm_head(os.path.join(args.out, "decoder_model_quantized.onnx"))
    print("done:", args.out, {f: os.path.getsize(os.path.join(args.out, f)) for f in sorted(os.listdir(args.out))})


if __name__ == "__main__":
    main()
