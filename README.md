# dg-osu

> osu! 但是 Miss 就挨电！

本项目使用 [Tosu](https://github.com/tosuapp/tosu) 读取 osu! 的数据，当检测到
在游玩中有 Miss 时向 [dg-backend](https://github.com/ZayrexDev/dg-backend) 中继发送设备控制请求，
并最终触发 DG-LAB 的设备。

## 免责声明

本项目仅供技术研究、个人娱乐及学习交流使用。
项目通过检测 osu! 游戏中的事件触发外部设备，
其功能可能涉及电刺激或其他形式的物理反馈。

完整的免责声明请在 [这里](DISCLAIMER.md) 查看。

请在使用本项目及其相关项目时详阅以上声明。
继续使用即表示你已阅读并理解上述声明，
并愿意自行承担使用过程中相应的风险与责任。

## 快速开始

### 1. 环境要求

- Java 25+（JDK）
- Maven
- Node.js
- [tosu](https://github.com/tosuapp/tosu)

### 2. 编译项目

`dg-osu` 依赖 `dg-controller`，需要先将其安装到本地 Maven 仓库。

```bash
git clone https://github.com/ZayrexDev/dg-controller.git
cd dg-controller
mvn install
```

然后编译 `dg-osu`：

```bash
git clone https://github.com/ZayrexDev/dg-osu.git
cd dg-osu
mvn package
```

编译完成后，可执行 JAR 文件将生成在 `target/` 目录下。

### 3. 启动后端

克隆并安装后端依赖：

```bash
git clone https://github.com/ZayrexDev/dg-backend.git
cd dg-backend
npm install
```

创建配置文件：

```bash
cp config.example.json config.json
```

编辑 "config.json"，设置一个非空的认证 Token：

```json
{
  "host": "127.0.0.1",
  "port": 8081,
  "token": "YOUR_SECRET_TOKEN",
  "simulateDevice": true,
  "relayUrl": "",
  "relayExtUrl": ""
}
```

其他配置暂时保持默认即可。之后启动后端：

```bash
npm start
```

默认配置为 `simulateDevice: true`。 
此模式下后端会模拟设备操作，
无需连接真实设备即可测试整个控制链路。

### 4. 配置并启动 dg-osu

进入 `dg-osu` 目录，创建控制器配置文件：

```bash
cp controller.example.properties controller.properties
```

编辑 `controller.properties`：

```properties
backend.url=http://127.0.0.1:8081/events
backend.token=YOUR_SECRET_TOKEN
channel=A
intensity.min=10
intensity.base=15
intensity.max=20
```

确保 `backend.token` 与 `dg-backend/config.json` 中配置的 Token 一致。

之后启动插件：

```bash
java -jar target/dg-osu-1.0-SNAPSHOT.jar
```

默认情况下，插件会连接运行在 `http://127.0.0.1:24050` 的 tosu 服务，并监听 "/websocket/v2" 数据流。

首次启动时，如果当前目录下不存在 `config.yml`，插件会自动从内置资源中提取默认配置。
若 tosu 使用了其他地址或端口，可以修改该文件。

### 5. 验证运行

1. 确保 tosu 已启动，且 WebSocket 接口可以正常访问。
2. 确保 `dg-backend` 和 `dg-osu` 均已启动。
3. 进入 osu! 游戏并开始一局游戏。
4. 查看控制台日志，确认插件成功接收游戏状态并向后端发送请求。

### 6. 连接真实设备（可选）

确认模拟模式运行正常后，可以进一步启用真实设备控制。

修改 `dg-backend/config.json` 的以下两个字段：

```json
{
  "simulateDevice": false,
  "relayUrl": "YOUR_V4_RELAY_WEBSOCKET_URL"
}
```

其中 `relayUrl` 需要填写兼容 DG-LAB V4 协议的 WebSocket Relay 地址，也可以使用自行部署的 Relay 服务。

[官方Relay](https://github.com/dungeonlab-open/dglab-websocket-server)

重启后端，服务会自动连接 Relay，并在终端输出设备配对二维码。

使用 DG-LAB APP 扫描二维码完成配对。配对成功后，后端即可将控制请求转发至已连接的设备。

## 实时强度 Overlay

<img width="232" height="130" alt="Image_1796784103697_691" src="https://github.com/user-attachments/assets/5aed3a75-c6d3-4f77-9283-a9e75598d9c0" />

程序提供了一个显示实时强度的 Overlay，
可以添加到 OBS 或其他软件的浏览器源中显示。

请在正常搭建并运行后，使用以下地址：

```
http://127.0.0.1:8765/overlay.html
```

其中端口可在 `config.yml` 自行配置。

## 配置强度

每次触发的强度取决于 `controller.properties` 中的以下几个值：

```properties
intensity.min=10
intensity.base=15
intensity.max=20
```

其中，`intensity.min` 为每次触发最小的强度，`intensity.max` 为每次触发最大的强度。

在当前版本中，每次触发的强度由以下公式计算：

```
(comboLoss / maxCombo) * 4 * intensity.base
```

其中，`comboLoss` 为本次 Miss 损失的 Combo 数量，`maxCombo` 为正在游玩的谱面的最大连击数。 
计算的结果在实际使用前会被强制调整到 `intensity.min` 和 `intensity.max` 之间。

这意味着不管有多少 Combo ，只要发生了 Miss 就会触发一次，且强度至少为 `intensity.min`。
随着 Combo 增多，下次 Miss 触发的强度也会慢慢增加，速度取决于 `intensity.base` ，但最终不会超过 `intensity.max` 。
