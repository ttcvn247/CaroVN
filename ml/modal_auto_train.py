"""
CaroVN — Hệ thống Tự học Liên tục 24/7 trên Modal.com Cloud GPU (T4)
====================================================================
Lịch chạy: 4 lần/ngày (mỗi 6 tiếng: 00:00, 06:00, 12:00, 18:00 UTC) = 120 lần/tháng.

Dự toán chi phí an toàn tuyệt đối dưới gói $30/tháng miễn phí của Modal:
- Thời gian thực tế mỗi lần chạy: ~7 phút (80 ván Self-Play batch + ván Supabase + train + Arena 24 ván)
  -> 120 lần × 7 phút = 14 giờ GPU T4/tháng × $0.59/giờ ≈ $8.26 / tháng (chỉ dùng ~27% credit miễn phí!).
- Giới hạn cứng (timeout = 900s = 15 phút/lần):
  -> Kể cả chạy kịch trần 120 lần × 15 phút = 30 giờ × $0.59 = $17.70 / tháng (luôn dưới $30!).

Cách triển khai (chỉ làm 1 lần duy nhất):
  1. pip install modal
  2. modal setup
  3. Tạo Secret tên "caro-vn-secrets" trên https://modal.com/secrets gồm 4 biến:
       - SUPABASE_URL=https://laejmgmqspbpxeuzewds.supabase.co
       - SUPABASE_SECRET_KEY=sb_secret_...
       - GITHUB_REPO=ttcvn247/CaroVN
       - GITHUB_TOKEN=ghp_... (Personal Access Token có quyền Contents: Read & Write)
  4. modal deploy ml/modal_auto_train.py
  (Chạy thử ngay 1 lần: modal run ml/modal_auto_train.py)
"""

import hashlib
import json
import math
import os
import time
import urllib.request
from datetime import datetime, timezone

import modal

# ============================================================================
# Cấu hình Modal App, Image & Persistent Volume
# ============================================================================
app = modal.App("carovn-alphazero-auto-train")

gpu_image = (
    modal.Image.debian_slim(python_version="3.11")
    .pip_install("tensorflow[and-cuda]==2.17.0", "keras==3.4.1", "numpy==1.26.4")
)

# Lưu trữ bền vững trọng số model đương kim vô địch (champion.weights.h5) giữa các lần chạy 6 tiếng
model_volume = modal.Volume.from_name("carovn-models", create_if_missing=True)
VOL_DIR = "/vol"
CHAMPION_PATH = f"{VOL_DIR}/champion.weights.h5"
META_PATH = f"{VOL_DIR}/champion_meta.json"

BOARD_SIZE = 20
WIN_COUNT = 5
SELF_PLAY_GAMES = 80       # 80 ván × 4 lần/ngày = 320 ván/ngày (~9.600 ván/tháng!)
MCTS_SIMULATIONS = 60
EPOCHS = 6
BATCH_SIZE = 128
ARENA_GAMES = 24           # 12 cầm X + 12 cầm O (chạy batch GPU cực nhanh ~1.5 phút)
ARENA_PROMOTE_WINRATE = 0.54


@app.function(
    image=gpu_image,
    gpu="T4",
    timeout=900,  # Khóa trần cứng 15 phút/lần -> tối đa $17.70/tháng (an toàn dưới $30)
    volumes={VOL_DIR: model_volume},
    secrets=[modal.Secret.from_name("caro-vn-secrets")],
    schedule=modal.Cron("0 */6 * * *"),  # Tự động chạy đều đặn 4 lần/ngày (mỗi 6 tiếng)
)
def train_and_publish_cycle():
    import numpy as np
    import tensorflow as tf
    from tensorflow.keras import layers, models

    cycle_start = time.time()
    print(f"[CaroVN Modal] Start cycle at {datetime.now(timezone.utc).isoformat()} | GPUs: {tf.config.list_physical_devices('GPU')}", flush=True)

    dirs = ((0, 1), (1, 0), (1, 1), (1, -1))

    class VietnamCaroEnv:
        __slots__ = ("size", "block_two_ends", "board", "current_player", "last_move", "move_count")

        def __init__(self, size=BOARD_SIZE, block_two_ends=True):
            self.size = size
            self.block_two_ends = block_two_ends
            self.board = np.zeros((size, size), dtype=np.int8)
            self.current_player = 1
            self.last_move = None
            self.move_count = 0

        def clone(self):
            e = VietnamCaroEnv(self.size, self.block_two_ends)
            e.board = self.board.copy()
            e.current_player = self.current_player
            e.last_move = self.last_move
            e.move_count = self.move_count
            return e

        def step(self, r, c):
            p = self.current_player
            self.board[r, c] = p
            self.last_move = (r, c)
            self.move_count += 1
            self.current_player = -p
            if self._check_win(r, c, p):
                return True, p
            if self.move_count >= self.size * self.size:
                return True, 0
            return False, 0

        def _check_win(self, row, col, player):
            opp = -player
            for dr, dc in dirs:
                cnt = 1
                r, c = row + dr, col + dc
                while 0 <= r < self.size and 0 <= c < self.size and self.board[r, c] == player:
                    cnt += 1; r += dr; c += dc
                b_pos = 0 <= r < self.size and 0 <= c < self.size and self.board[r, c] == opp
                r, c = row - dr, col - dc
                while 0 <= r < self.size and 0 <= c < self.size and self.board[r, c] == player:
                    cnt += 1; r -= dr; c -= dc
                b_neg = 0 <= r < self.size and 0 <= c < self.size and self.board[r, c] == opp
                if cnt >= WIN_COUNT and not (self.block_two_ends and b_pos and b_neg):
                    return True
            return False

        def candidate_moves(self, radius=2):
            if self.move_count == 0:
                mid = self.size // 2
                return [(mid, mid)]
            occ = np.argwhere(self.board != 0)
            mask = np.zeros((self.size, self.size), dtype=bool)
            for r, c in occ:
                r0, r1 = max(0, r - radius), min(self.size, r + radius + 1)
                c0, c1 = max(0, c - radius), min(self.size, c + radius + 1)
                mask[r0:r1, c0:c1] = True
            mask &= (self.board == 0)
            return [tuple(x) for x in np.argwhere(mask)]

        def to_nhwc_tensor(self):
            me = self.current_player
            x = np.zeros((self.size, self.size, 5), dtype=np.float32)
            x[:, :, 0] = (self.board == me)
            x[:, :, 1] = (self.board == -me)
            x[:, :, 2] = (self.board == 0)
            if self.last_move is not None:
                x[self.last_move[0], self.last_move[1], 3] = 1.0
            if self.block_two_ends:
                x[:, :, 4] = 1.0
            return x

    def se_res_block(x, channels):
        h = layers.Conv2D(channels, 3, padding="same", use_bias=False)(x)
        h = layers.BatchNormalization()(h)
        h = layers.ReLU()(h)
        h = layers.Conv2D(channels, 3, padding="same", use_bias=False)(h)
        h = layers.BatchNormalization()(h)
        se = layers.GlobalAveragePooling2D()(h)
        se = layers.Dense(channels // 8, activation="relu")(se)
        se = layers.Dense(channels, activation="sigmoid")(se)
        se = layers.Reshape((1, 1, channels))(se)
        h = layers.Multiply()([h, se])
        return layers.ReLU()(layers.Add()([x, h]))

    def build_caro_net(channels=64, num_blocks=6):
        inp = layers.Input(shape=(BOARD_SIZE, BOARD_SIZE, 5), name="board_features")
        x = layers.Conv2D(channels, 3, padding="same", use_bias=False)(inp)
        x = layers.BatchNormalization()(x)
        x = layers.ReLU()(x)
        for _ in range(num_blocks):
            x = se_res_block(x, channels)

        p = layers.Conv2D(2, 1, padding="same", use_bias=False)(x)
        p = layers.BatchNormalization()(p)
        p = layers.ReLU()(p)
        p = layers.Flatten()(p)
        policy = layers.Dense(BOARD_SIZE * BOARD_SIZE, activation="softmax", name="policy")(p)

        v = layers.Conv2D(1, 1, padding="same", use_bias=False)(x)
        v = layers.BatchNormalization()(v)
        v = layers.ReLU()(v)
        v = layers.Flatten()(v)
        v = layers.Dense(64, activation="relu")(v)
        value = layers.Dense(1, activation="tanh", name="value")(v)

        m = models.Model(inputs=inp, outputs=[policy, value])
        m.compile(
            optimizer=tf.keras.optimizers.Adam(1e-3),
            loss={"policy": "categorical_crossentropy", "value": "mse"},
            loss_weights={"policy": 1.0, "value": 1.0},
        )
        return m

    class MCTSNode:
        __slots__ = ("prior", "visits", "value_sum", "children")

        def __init__(self, prior=0.0):
            self.prior = prior
            self.visits = 0
            self.value_sum = 0.0
            self.children = {}

        def q_value(self):
            return self.value_sum / self.visits if self.visits > 0 else 0.0

    # 1. Nạp Champion hiện tại từ Modal Volume (hoặc khởi tạo mới nếu chạy lần đầu)
    has_champion = os.path.exists(CHAMPION_PATH)
    meta = {"iteration": 1, "elo": 1600}
    if os.path.exists(META_PATH):
        with open(META_PATH, "r", encoding="utf-8") as f:
            meta = json.load(f)

    if has_champion:
        champion = build_caro_net()
        champion.load_weights(CHAMPION_PATH)
        candidate = build_caro_net()
        candidate.set_weights(champion.get_weights())
        candidate.compile(
            optimizer=tf.keras.optimizers.Adam(7e-4),
            loss={"policy": "categorical_crossentropy", "value": "mse"},
            loss_weights={"policy": 1.0, "value": 1.0},
        )
        print(f"[CaroVN Modal] Loaded champion (iter={meta['iteration']}, elo={meta['elo']})", flush=True)
    else:
        champion = None
        candidate = build_caro_net()
        print("[CaroVN Modal] First run: initialized fresh SE-ResNet", flush=True)

    @tf.function(reduce_retracing=True)
    def predict_candidate(x):
        return candidate(x, training=False)

    # 2. Chạy Self-Play song song theo lô GPU
    def run_batched_self_play(num_games=SELF_PLAY_GAMES, simulations=MCTS_SIMULATIONS, c_puct=1.4):
        t0 = time.time()
        envs = [VietnamCaroEnv() for _ in range(num_games)]
        histories = [[] for _ in range(num_games)]
        done_flags = [False] * num_games
        winners = [0] * num_games
        step_num = 0

        while not all(done_flags) and step_num < 95:
            step_num += 1
            active_ids = [i for i, d in enumerate(done_flags) if not d]
            roots = {i: MCTSNode() for i in active_ids}

            root_batch = np.stack([envs[i].to_nhwc_tensor() for i in active_ids], axis=0)
            p_batch, _ = predict_candidate(tf.constant(root_batch, dtype=tf.float32))
            p_batch = p_batch.numpy()

            for b_idx, gid in enumerate(active_ids):
                cands = envs[gid].candidate_moves()
                p_np = p_batch[b_idx]
                noise = np.random.dirichlet([0.3] * len(cands))
                ps = sum(p_np[r * BOARD_SIZE + c] for r, c in cands) + 1e-8
                root = roots[gid]
                for k, (r, c) in enumerate(cands):
                    root.children[(r, c)] = MCTSNode(prior=float(0.75 * (p_np[r * BOARD_SIZE + c] / ps) + 0.25 * noise[k]))

            for _ in range(simulations):
                eval_nodes, eval_envs, eval_paths = [], [], []
                for gid in active_ids:
                    sim_env = envs[gid].clone()
                    node = roots[gid]
                    path = [node]
                    done, w = False, 0
                    while node.children:
                        sqrt_n = math.sqrt(node.visits + 1)
                        best_mv, best_ch = max(
                            node.children.items(),
                            key=lambda kv: -kv[1].q_value() + c_puct * kv[1].prior * sqrt_n / (1 + kv[1].visits),
                        )
                        done, w = sim_env.step(best_mv[0], best_mv[1])
                        node = best_ch
                        path.append(node)
                        if done:
                            break
                    if done:
                        v = 0.0 if w == 0 else (-1.0 if w != sim_env.current_player else 1.0)
                        for n in reversed(path):
                            n.visits += 1; n.value_sum += v; v = -v
                    else:
                        eval_nodes.append(node); eval_envs.append(sim_env); eval_paths.append(path)

                if eval_envs:
                    leaf_batch = np.stack([e.to_nhwc_tensor() for e in eval_envs], axis=0)
                    lp_batch, lv_batch = predict_candidate(tf.constant(leaf_batch, dtype=tf.float32))
                    lp_np, lv_np = lp_batch.numpy(), lv_batch.numpy()
                    for b_idx, (node, sim_env, path) in enumerate(zip(eval_nodes, eval_envs, eval_paths)):
                        cands = sim_env.candidate_moves()
                        p_arr = lp_np[b_idx]
                        ps = sum(p_arr[r * BOARD_SIZE + c] for r, c in cands) + 1e-8
                        for r, c in cands:
                            node.children[(r, c)] = MCTSNode(prior=float(p_arr[r * BOARD_SIZE + c] / ps))
                        v = float(lv_np[b_idx, 0])
                        for n in reversed(path):
                            n.visits += 1; n.value_sum += v; v = -v

            for gid in active_ids:
                root = roots[gid]
                pi = np.zeros(BOARD_SIZE * BOARD_SIZE, dtype=np.float32)
                tv = sum(ch.visits for ch in root.children.values()) + 1e-8
                for (r, c), ch in root.children.items():
                    pi[r * BOARD_SIZE + c] = ch.visits / tv
                histories[gid].append((envs[gid].to_nhwc_tensor(), pi, envs[gid].current_player))
                idx = np.random.choice(len(pi), p=pi) if envs[gid].move_count < 12 else int(np.argmax(pi))
                d, w = envs[gid].step(idx // BOARD_SIZE, idx % BOARD_SIZE)
                if d:
                    done_flags[gid] = True
                    winners[gid] = w

        samples = []
        for gid in range(num_games):
            w = winners[gid]
            for state, pi, player in histories[gid]:
                z = 0.0 if w == 0 else float(w * player)
                samples.append((state, pi, z))
        print(f"[Self-Play] {num_games} games -> {len(samples)} states in {time.time() - t0:.1f}s", flush=True)
        return samples

    # 3. Kéo ván đấu thực tế từ Supabase
    supabase_url = os.environ.get("SUPABASE_URL", "").strip().rstrip("/")
    supabase_secret = os.environ.get("SUPABASE_SECRET_KEY", "").strip()
    human_samples = []
    if supabase_url and supabase_secret:
        try:
            url = f"{supabase_url}/rest/v1/match_telemetry?board_size=eq.{BOARD_SIZE}&select=block_two_ends_no_win,winner,moves&order=created_at.desc&limit=500"
            req = urllib.request.Request(url, headers={"apikey": supabase_secret, "Accept": "application/json"})
            with urllib.request.urlopen(req, timeout=15) as resp:
                matches = json.loads(resp.read().decode("utf-8"))
            for m in matches:
                w = 1 if m["winner"] == "X" else (-1 if m["winner"] == "O" else 0)
                env = VietnamCaroEnv(BOARD_SIZE, bool(m.get("block_two_ends_no_win", True)))
                for tok in m.get("moves", []):
                    _, rc = tok.split(":")
                    r, c = map(int, rc.split(","))
                    pi = np.zeros(BOARD_SIZE * BOARD_SIZE, dtype=np.float32)
                    pi[r * BOARD_SIZE + c] = 1.0
                    human_samples.append((env.to_nhwc_tensor(), pi, float(w * env.current_player) if w != 0 else 0.0))
                    env.step(r, c)
            print(f"[Supabase] Loaded {len(matches)} matches -> {len(human_samples)} states", flush=True)
        except Exception as e:
            print(f"[Supabase] Warning: {e}", flush=True)

    self_play_samples = run_batched_self_play()
    all_samples = human_samples + self_play_samples

    # 4. 8x Augmentation & Train trên GPU
    X_list, P_list, V_list = [], [], []
    for state, pi, z in all_samples:
        p2d = pi.reshape(BOARD_SIZE, BOARD_SIZE)
        for k in range(4):
            sr = np.rot90(state, k, axes=(0, 1))
            pr = np.rot90(p2d, k).reshape(-1)
            X_list.append(sr); P_list.append(pr); V_list.append(z)
            sf = np.flip(sr, axis=1)
            pf = np.flip(pr.reshape(BOARD_SIZE, BOARD_SIZE), axis=1).reshape(-1)
            X_list.append(sf); P_list.append(pf); V_list.append(z)

    X = np.array(X_list, dtype=np.float32)
    P = np.array(P_list, dtype=np.float32)
    V = np.array(V_list, dtype=np.float32)
    print(f"[Train] {len(X)} augmented states, {EPOCHS} epochs...", flush=True)
    candidate.fit(X, {"policy": P, "value": V}, batch_size=BATCH_SIZE, epochs=EPOCHS, shuffle=True, verbose=2)

    # 5. Đấu trường Arena (Candidate vs Champion — 24 ván song song trên GPU)
    should_promote = not has_champion
    win_rate = 1.0
    if has_champion:
        @tf.function(reduce_retracing=True)
        def predict_champ(x):
            return champion(x, training=False)

        envs = [VietnamCaroEnv() for _ in range(ARENA_GAMES)]
        cand_sides = [1 if i < ARENA_GAMES // 2 else -1 for i in range(ARENA_GAMES)]
        done_flags = [False] * ARENA_GAMES
        winners = [0] * ARENA_GAMES

        for _ in range(100):
            if all(done_flags):
                break
            cand_ids = [i for i in range(ARENA_GAMES) if not done_flags[i] and envs[i].current_player == cand_sides[i]]
            champ_ids = [i for i in range(ARENA_GAMES) if not done_flags[i] and envs[i].current_player != cand_sides[i]]

            for group_ids, fn in ((cand_ids, predict_candidate), (champ_ids, predict_champ)):
                if not group_ids:
                    continue
                batch = np.stack([envs[i].to_nhwc_tensor() for i in group_ids], axis=0)
                p_out, _ = fn(tf.constant(batch, dtype=tf.float32))
                p_np = p_out.numpy()
                for b_idx, gid in enumerate(group_ids):
                    cands = envs[gid].candidate_moves()
                    best_rc = max(cands, key=lambda rc: p_np[b_idx][rc[0] * BOARD_SIZE + rc[1]])
                    d, w = envs[gid].step(best_rc[0], best_rc[1])
                    if d:
                        done_flags[gid] = True
                        winners[gid] = w

        cand_points = 0.0
        for i in range(ARENA_GAMES):
            if winners[i] == cand_sides[i]:
                cand_points += 1.0
            elif winners[i] == 0:
                cand_points += 0.5
        win_rate = cand_points / ARENA_GAMES
        should_promote = win_rate >= ARENA_PROMOTE_WINRATE
        print(f"[Arena] Candidate score: {cand_points}/{ARENA_GAMES} ({win_rate*100:.1f}%) -> promote={should_promote}", flush=True)

    if not should_promote:
        print(f"[CaroVN Modal] Kept current champion. Total cycle: {time.time() - cycle_start:.1f}s", flush=True)
        return {"promoted": False, "win_rate": win_rate}

    # 6. Lưu Champion mới vào Volume + Export TFLite FP16
    new_iter = meta["iteration"] + 1
    new_elo = int(meta["elo"] + (win_rate - 0.5) * 200) if has_champion else 1600
    version_tag = f"v1.{new_iter}.0"

    candidate.save_weights(CHAMPION_PATH)
    with open(META_PATH, "w", encoding="utf-8") as f:
        json.dump({"iteration": new_iter, "elo": new_elo, "version": version_tag}, f)
    model_volume.commit()

    converter = tf.lite.TFLiteConverter.from_keras_model(candidate)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.target_spec.supported_types = [tf.float16]
    tflite_bytes = converter.convert()
    sha256 = hashlib.sha256(tflite_bytes).hexdigest()
    file_name = f"caro_vn_20x20_{version_tag}.tflite"
    print(f"[Export] {file_name} ({len(tflite_bytes)/1024/1024:.2f} MB) | sha256={sha256}", flush=True)

    # 7. Tự động tạo GitHub Release & Upload .tflite
    gh_repo = os.environ.get("GITHUB_REPO", "").strip()
    gh_token = os.environ.get("GITHUB_TOKEN", "").strip()
    download_url = ""
    if gh_repo and gh_token:
        rel_payload = json.dumps({
            "tag_name": version_tag,
            "name": f"AI Model {version_tag} (Elo ~{new_elo})",
            "body": f"Auto-trained on Modal T4 GPU. Arena win-rate: {win_rate*100:.1f}%. SHA-256: `{sha256}`",
        }).encode("utf-8")
        req = urllib.request.Request(
            f"https://api.github.com/repos/{gh_repo}/releases",
            data=rel_payload,
            headers={
                "Authorization": f"Bearer {gh_token}",
                "Accept": "application/vnd.github+json",
                "Content-Type": "application/json",
            },
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=20) as resp:
            rel_data = json.loads(resp.read().decode("utf-8"))
        upload_url = rel_data["upload_url"].split("{")[0] + f"?name={file_name}"
        up_req = urllib.request.Request(
            upload_url,
            data=tflite_bytes,
            headers={
                "Authorization": f"Bearer {gh_token}",
                "Accept": "application/vnd.github+json",
                "Content-Type": "application/octet-stream",
            },
            method="POST",
        )
        with urllib.request.urlopen(up_req, timeout=60) as up_resp:
            asset = json.loads(up_resp.read().decode("utf-8"))
            download_url = asset["browser_download_url"]
        print(f"[GitHub Release] Uploaded -> {download_url}", flush=True)

    # 8. Tự động kích hoạt OTA trong Supabase `ai_model_releases`
    if supabase_url and supabase_secret and download_url:
        deact_req = urllib.request.Request(
            f"{supabase_url}/rest/v1/ai_model_releases?board_size=eq.{BOARD_SIZE}&is_active=eq.true",
            data=json.dumps({"is_active": False}).encode("utf-8"),
            headers={
                "apikey": supabase_secret,
                "Content-Type": "application/json",
                "Prefer": "return=minimal",
            },
            method="PATCH",
        )
        urllib.request.urlopen(deact_req, timeout=15).read()

        ins_payload = json.dumps({
            "version": version_tag,
            "board_size": BOARD_SIZE,
            "elo_rating": new_elo,
            "download_url": download_url,
            "sha256": sha256,
            "file_size_bytes": len(tflite_bytes),
            "is_active": True,
        }).encode("utf-8")
        ins_req = urllib.request.Request(
            f"{supabase_url}/rest/v1/ai_model_releases",
            data=ins_payload,
            headers={
                "apikey": supabase_secret,
                "Content-Type": "application/json",
                "Prefer": "return=minimal",
            },
            method="POST",
        )
        urllib.request.urlopen(ins_req, timeout=15).read()
        print(f"[Supabase OTA] Activated {version_tag}!", flush=True)

    print(f"[CaroVN Modal] DONE {version_tag} in {time.time() - cycle_start:.1f}s!", flush=True)
    return {"promoted": True, "version": version_tag, "elo": new_elo, "win_rate": win_rate}


@app.local_entrypoint()
def main():
    result = train_and_publish_cycle.remote()
    print("Result:", result)
