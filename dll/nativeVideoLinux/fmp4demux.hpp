// 轻量 fragmented MP4 (moof/traf/trun) 解封装。
// 只解析第一条 H.264 视频轨，输出样本索引，供 OpenH264 解码。
// 不依赖任何第三方库；标准 MP4 由 minimp4 处理，这里只负责 fMP4。

#ifndef SKYDIAO_FMP4DEMUX_HPP
#define SKYDIAO_FMP4DEMUX_HPP

#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <utility>
#include <vector>

namespace skydiao_fmp4 {

struct Sample {
    uint64_t offset = 0;
    uint32_t size = 0;
    int64_t dtsUs = 0;
    int64_t ptsUs = 0;
    uint32_t durationUs = 0;
    bool sync = false;
};

struct StscEntry {
    uint32_t firstChunk = 0;
    uint32_t samplesPerChunk = 0;
    uint32_t sampleDescriptionIndex = 0;
};

struct SttsEntry {
    uint32_t count = 0;
    uint32_t delta = 0;
};

struct CttsEntry {
    uint32_t count = 0;
    int32_t offset = 0;
};

struct SampleTable {
    uint32_t sampleCount = 0;
    uint32_t uniformSize = 0;
    std::vector<uint32_t> sizes;
    std::vector<uint64_t> chunkOffsets;
    std::vector<StscEntry> stsc;
    std::vector<SttsEntry> stts;
    std::vector<CttsEntry> ctts;
    std::vector<uint32_t> syncSamples;
    bool valid = false;
};

struct VideoTrack {
    int width = 0;
    int height = 0;
    uint32_t timescale = 0;
    uint32_t id = 0;
    unsigned lengthSize = 4;
    std::vector<uint8_t> spsPps;
    std::vector<Sample> samples;
    SampleTable table;
};

struct AudioTrack {
    uint32_t timescale = 0;
    uint32_t id = 0;
    int sampleRate = 0;
    int channels = 0;
    std::vector<uint8_t> asc; // AudioSpecificConfig
    std::vector<Sample> samples;
    SampleTable table;
};

namespace detail {

inline uint32_t be32(const uint8_t* p) {
    return (static_cast<uint32_t>(p[0]) << 24) | (static_cast<uint32_t>(p[1]) << 16)
           | (static_cast<uint32_t>(p[2]) << 8) | p[3];
}

inline uint64_t be64(const uint8_t* p) {
    return (static_cast<uint64_t>(be32(p)) << 32) | be32(p + 4);
}

inline uint32_t fourcc(char a, char b, char c, char d) {
    return (static_cast<uint32_t>(a) << 24) | (static_cast<uint32_t>(b) << 16)
           | (static_cast<uint32_t>(c) << 8) | d;
}

constexpr uint32_t kMoov = 0x6D6F6F76; // 'moov'
constexpr uint32_t kMoof = 0x6D6F6F66; // 'moof'
constexpr uint32_t kTrak = 0x7472616B; // 'trak'
constexpr uint32_t kMdia = 0x6D646961; // 'mdia'
constexpr uint32_t kMinf = 0x6D696E66; // 'minf'
constexpr uint32_t kStbl = 0x7374626C; // 'stbl'
constexpr uint32_t kStsd = 0x73747364; // 'stsd'
constexpr uint32_t kAvc1 = 0x61766331; // 'avc1'
constexpr uint32_t kAvc3 = 0x61766333; // 'avc3'
constexpr uint32_t kAvcC = 0x61766343; // 'avcC'
constexpr uint32_t kTkhd = 0x746B6864; // 'tkhd'
constexpr uint32_t kMdhd = 0x6D646864; // 'mdhd'
constexpr uint32_t kHdlr = 0x68646C72; // 'hdlr'
constexpr uint32_t kTraf = 0x74726166; // 'traf'
constexpr uint32_t kTfhd = 0x74666864; // 'tfhd'
constexpr uint32_t kTfdt = 0x74666474; // 'tfdt'
constexpr uint32_t kTrun = 0x7472756E; // 'trun'
constexpr uint32_t kVideo = 0x76696465; // 'vide'
constexpr uint32_t kStts = 0x73747473; // 'stts'
constexpr uint32_t kCtts = 0x63747473; // 'ctts'
constexpr uint32_t kStsc = 0x73747363; // 'stsc'
constexpr uint32_t kStsz = 0x7374737A; // 'stsz'
constexpr uint32_t kStco = 0x7374636F; // 'stco'
constexpr uint32_t kCo64 = 0x636F3634; // 'co64'
constexpr uint32_t kStss = 0x73747373; // 'stss'
constexpr uint32_t kSoun = 0x736F756E; // 'soun'
constexpr uint32_t kMp4a = 0x6D703461; // 'mp4a'
constexpr uint32_t kEsds = 0x65736473; // 'esds'

struct Header {
    uint32_t type = 0;
    uint64_t start = 0;
    uint64_t payload = 0;
    uint64_t end = 0;
};

inline bool readHeader(FILE* file, uint64_t pos, uint64_t limit, Header& out) {
    if (pos + 8 > limit) {
        return false;
    }
    if (fseeko(file, static_cast<off_t>(pos), SEEK_SET) != 0) {
        return false;
    }
    uint8_t raw[16];
    if (fread(raw, 1, 8, file) != 8) {
        return false;
    }

    uint64_t size = be32(raw);
    uint32_t type = be32(raw + 4);
    uint64_t payload = pos + 8;

    if (size == 1) {
        if (fread(raw, 1, 8, file) != 8) {
            return false;
        }
        size = be64(raw);
        payload += 8;
    } else if (size == 0) {
        size = limit - pos;
    }

    if (size < payload - pos || pos + size > limit) {
        return false;
    }

    out.type = type;
    out.start = pos;
    out.payload = payload;
    out.end = pos + size;
    return true;
}

inline bool readPayload(FILE* file, const Header& header, std::vector<uint8_t>& out) {
    uint64_t size = header.end - header.payload;
    if (size > 64ull * 1024 * 1024) {
        return false;
    }
    out.resize(static_cast<size_t>(size));
    if (size == 0) {
        return true;
    }
    if (fseeko(file, static_cast<off_t>(header.payload), SEEK_SET) != 0) {
        return false;
    }
    return fread(out.data(), 1, out.size(), file) == out.size();
}

struct MemBox {
    uint32_t type = 0;
    size_t payload = 0;
    size_t end = 0;
};

inline bool nextBox(const uint8_t* data, size_t limit, size_t& pos, MemBox& out) {
    if (pos + 8 > limit) {
        return false;
    }
    uint64_t size = be32(data + pos);
    uint32_t type = be32(data + pos + 4);
    size_t payload = pos + 8;

    if (size == 1) {
        if (payload + 8 > limit) {
            return false;
        }
        size = be64(data + payload);
        payload += 8;
    } else if (size == 0) {
        size = limit - pos;
    }

    if (size < payload - pos || pos + size > limit) {
        return false;
    }

    out.type = type;
    out.payload = payload;
    out.end = pos + static_cast<size_t>(size);
    pos = out.end;
    return true;
}

inline void appendStartCode(std::vector<uint8_t>& out) {
    out.push_back(0);
    out.push_back(0);
    out.push_back(0);
    out.push_back(1);
}

inline bool parseAvcC(const uint8_t* data, size_t start, size_t end, VideoTrack& track) {
    if (start + 7 > end) {
        return false;
    }
    const uint8_t* p = data + start;
    size_t size = end - start;
    track.lengthSize = (p[4] & 3u) + 1u;

    size_t pos = 5;
    int spsCount = p[pos++] & 0x1F;
    for (int i = 0; i < spsCount; ++i) {
        if (pos + 2 > size) {
            return false;
        }
        int len = (p[pos] << 8) | p[pos + 1];
        pos += 2;
        if (len <= 0 || pos + len > size) {
            return false;
        }
        appendStartCode(track.spsPps);
        track.spsPps.insert(track.spsPps.end(), p + pos, p + pos + len);
        pos += len;
    }

    if (pos >= size) {
        return false;
    }
    int ppsCount = p[pos++];
    for (int i = 0; i < ppsCount; ++i) {
        if (pos + 2 > size) {
            return false;
        }
        int len = (p[pos] << 8) | p[pos + 1];
        pos += 2;
        if (len <= 0 || pos + len > size) {
            return false;
        }
        appendStartCode(track.spsPps);
        track.spsPps.insert(track.spsPps.end(), p + pos, p + pos + len);
        pos += len;
    }
    return !track.spsPps.empty();
}

inline bool parseStsd(const uint8_t* data, size_t start, size_t end, VideoTrack& track) {
    if (start + 8 > end) {
        return false;
    }
    uint32_t count = be32(data + start + 4);
    size_t pos = start + 8;

    for (uint32_t i = 0; i < count && pos + 8 <= end; ++i) {
        uint32_t size = be32(data + pos);
        uint32_t type = be32(data + pos + 4);
        if (size < 8 || pos + size > end) {
            return false;
        }

        if (type == kAvc1 || type == kAvc3) {
            if (size < 8 + 78) {
                pos += size;
                continue;
            }
            track.width = (data[pos + 8 + 24] << 8) | data[pos + 8 + 25];
            track.height = (data[pos + 8 + 26] << 8) | data[pos + 8 + 27];

            size_t child = pos + 8 + 78;
            size_t childEnd = pos + size;
            while (child + 8 <= childEnd) {
                uint32_t childSize = be32(data + child);
                uint32_t childType = be32(data + child + 4);
                if (childSize < 8 || child + childSize > childEnd) {
                    break;
                }
                if (childType == kAvcC) {
                    parseAvcC(data, child + 8, child + childSize, track);
                }
                child += childSize;
            }
        }
        pos += size;
    }
    return track.width > 0 && track.height > 0 && !track.spsPps.empty();
}

/**
 * 读取 MPEG-4 descriptor（tag + 可变长度）。
 * pos 指向 tag 字节；返回时 payload 为内容起点，next 为内容结束位置。
 */
inline bool readDescriptor(const uint8_t* data, size_t end, size_t& pos,
                    uint8_t& tag, size_t& payload, size_t& next) {
    if (pos + 2 > end) {
        return false;
    }
    tag = data[pos++];
    uint32_t len = 0;
    bool complete = false;
    for (int i = 0; i < 4; ++i) {
        if (pos >= end) {
            return false;
        }
        uint8_t byte = data[pos++];
        len = (len << 7) | (byte & 0x7Fu);
        if ((byte & 0x80u) == 0) {
            complete = true;
            break;
        }
    }
    if (!complete || pos + len > end) {
        return false;
    }
    payload = pos;
    next = pos + len;
    pos = next;
    return true;
}

inline bool parseEsds(const uint8_t* data, size_t start, size_t end, AudioTrack& track) {
    if (start + 4 > end) {
        return false;
    }
    size_t pos = start + 4; // version + flags
    uint8_t tag = 0;
    size_t payload = 0;
    size_t next = 0;

    // ES_Descriptor
    if (!readDescriptor(data, end, pos, tag, payload, next) || tag != 0x03) {
        return false;
    }
    size_t esEnd = next;
    size_t p = payload;
    if (p + 3 > esEnd) {
        return false;
    }
    uint8_t flags = data[p + 2];
    p += 3;
    if ((flags & 0x80u) != 0) {
        p += 2;
    }
    if ((flags & 0x40u) != 0) {
        if (p + 1 > esEnd) {
            return false;
        }
        p += 1 + static_cast<size_t>(data[p]);
    }
    if ((flags & 0x20u) != 0) {
        p += 2;
    }
    if (p > esEnd) {
        return false;
    }

    // DecoderConfigDescriptor
    if (!readDescriptor(data, esEnd, p, tag, payload, next) || tag != 0x04) {
        return false;
    }
    size_t configEnd = next;
    size_t q = payload + 13; // objectType + streamType + bufferSizeDB + maxBitrate + avgBitrate
    if (q > configEnd) {
        return false;
    }

    // DecoderSpecificInfo = AudioSpecificConfig
    if (!readDescriptor(data, configEnd, q, tag, payload, next) || tag != 0x05) {
        return false;
    }
    track.asc.assign(data + payload, data + next);
    return !track.asc.empty();
}

/**
 * 从 AudioSpecificConfig 读取采样率和声道数。
 */
inline bool parseAsc(const std::vector<uint8_t>& asc, int& sampleRate, int& channels) {
    if (asc.size() < 2) {
        return false;
    }
    static const int kRates[] = {
            96000, 88200, 64000, 48000, 44100, 32000, 24000,
            22050, 16000, 12000, 11025, 8000, 7350
    };

    size_t bitPos = 0;
    auto readBits = [&](int count) -> uint32_t {
        uint32_t value = 0;
        for (int i = 0; i < count; ++i) {
            size_t byte = bitPos >> 3;
            if (byte >= asc.size()) {
                return 0;
            }
            int bit = 7 - static_cast<int>(bitPos & 7u);
            value = (value << 1) | ((asc[byte] >> bit) & 1u);
            ++bitPos;
        }
        return value;
    };

    uint32_t objectType = readBits(5);
    if (objectType == 31) {
        readBits(6);
    }
    uint32_t index = readBits(4);
    if (index == 15) {
        sampleRate = static_cast<int>(readBits(24));
    } else if (index < 13) {
        sampleRate = kRates[index];
    } else {
        return false;
    }
    if (sampleRate <= 0) {
        return false;
    }
    uint32_t config = readBits(4);
    // channelConfiguration 0 表示由 GASpecificConfig 定义，按立体声处理
    channels = config == 0 ? 2 : static_cast<int>(config);
    return true;
}

inline bool parseAudioStsd(const uint8_t* data, size_t start, size_t end, AudioTrack& track) {
    if (start + 8 > end) {
        return false;
    }
    uint32_t count = be32(data + start + 4);
    size_t pos = start + 8;

    for (uint32_t i = 0; i < count && pos + 8 <= end; ++i) {
        uint32_t size = be32(data + pos);
        uint32_t type = be32(data + pos + 4);
        if (size < 8 || pos + size > end) {
            return false;
        }

        if (type == kMp4a && size >= 36) {
            int channelCount = (data[pos + 24] << 8) | data[pos + 25];
            int sampleRate = static_cast<int>(be32(data + pos + 32) >> 16);

            size_t child = pos + 36;
            size_t childEnd = pos + size;
            while (child + 8 <= childEnd) {
                uint32_t childSize = be32(data + child);
                uint32_t childType = be32(data + child + 4);
                if (childSize < 8 || child + childSize > childEnd) {
                    break;
                }
                if (childType == kEsds) {
                    parseEsds(data, child + 8, child + childSize, track);
                }
                child += childSize;
            }

            if (!track.asc.empty()) {
                int rate = 0;
                int channels = 0;
                if (parseAsc(track.asc, rate, channels)) {
                    track.sampleRate = rate;
                    track.channels = channels;
                }
            }
            if (track.sampleRate <= 0) {
                track.sampleRate = sampleRate;
            }
            if (track.channels <= 0) {
                track.channels = channelCount;
            }
        }
        pos += size;
    }
    return track.sampleRate > 0 && track.channels > 0 && !track.asc.empty();
}

inline bool parseTkhd(const uint8_t* data, size_t start, size_t end, VideoTrack& track) {    if (start + 4 > end) {
        return false;
    }
    int version = data[start];
    size_t idOffset = start + 4 + (version == 1 ? 16 : 8);
    if (idOffset + 4 > end) {
        return false;
    }
    track.id = be32(data + idOffset);
    return true;
}

inline bool parseMdhd(const uint8_t* data, size_t start, size_t end, VideoTrack& track) {
    if (start + 4 > end) {
        return false;
    }
    int version = data[start];
    size_t tsOffset = start + 4 + (version == 1 ? 16 : 8);
    if (tsOffset + 4 > end) {
        return false;
    }
    track.timescale = be32(data + tsOffset);
    return true;
}

inline bool parseAudioTkhd(const uint8_t* data, size_t start, size_t end, AudioTrack& track) {
    if (start + 4 > end) {
        return false;
    }
    int version = data[start];
    size_t idOffset = start + 4 + (version == 1 ? 16 : 8);
    if (idOffset + 4 > end) {
        return false;
    }
    track.id = be32(data + idOffset);
    return true;
}

inline bool parseAudioMdhd(const uint8_t* data, size_t start, size_t end, AudioTrack& track) {
    if (start + 4 > end) {
        return false;
    }
    int version = data[start];
    size_t tsOffset = start + 4 + (version == 1 ? 16 : 8);
    if (tsOffset + 4 > end) {
        return false;
    }
    track.timescale = be32(data + tsOffset);
    return true;
}

inline bool parseHdlr(const uint8_t* data, size_t start, size_t end, uint32_t& handler) {    if (start + 12 > end) {
        return false;
    }
    handler = be32(data + start + 8);
    return true;
}

inline bool parseStsz(const uint8_t* data, size_t start, size_t end, SampleTable& table) {
    if (start + 12 > end) {
        return false;
    }
    table.uniformSize = be32(data + start + 4);
    table.sampleCount = be32(data + start + 8);
    if (table.sampleCount == 0) {
        return true;
    }
    if (table.uniformSize == 0) {
        if (start + 12 + static_cast<size_t>(table.sampleCount) * 4 > end) {
            return false;
        }
        table.sizes.resize(table.sampleCount);
        for (uint32_t i = 0; i < table.sampleCount; ++i) {
            table.sizes[i] = be32(data + start + 12 + static_cast<size_t>(i) * 4);
        }
    }
    return true;
}

inline bool parseStco(const uint8_t* data, size_t start, size_t end, SampleTable& table, bool wide) {
    if (start + 8 > end) {
        return false;
    }
    uint32_t count = be32(data + start + 4);
    size_t pos = start + 8;
    table.chunkOffsets.resize(count);
    for (uint32_t i = 0; i < count; ++i) {
        if (pos + (wide ? 8 : 4) > end) {
            return false;
        }
        table.chunkOffsets[i] = wide ? be64(data + pos) : be32(data + pos);
        pos += wide ? 8 : 4;
    }
    return true;
}

inline bool parseStsc(const uint8_t* data, size_t start, size_t end, SampleTable& table) {
    if (start + 8 > end) {
        return false;
    }
    uint32_t count = be32(data + start + 4);
    size_t pos = start + 8;
    table.stsc.resize(count);
    for (uint32_t i = 0; i < count; ++i) {
        if (pos + 12 > end) {
            return false;
        }
        table.stsc[i].firstChunk = be32(data + pos);
        table.stsc[i].samplesPerChunk = be32(data + pos + 4);
        table.stsc[i].sampleDescriptionIndex = be32(data + pos + 8);
        pos += 12;
    }
    return true;
}

inline bool parseStts(const uint8_t* data, size_t start, size_t end, SampleTable& table) {
    if (start + 8 > end) {
        return false;
    }
    uint32_t count = be32(data + start + 4);
    size_t pos = start + 8;
    table.stts.resize(count);
    for (uint32_t i = 0; i < count; ++i) {
        if (pos + 8 > end) {
            return false;
        }
        table.stts[i].count = be32(data + pos);
        table.stts[i].delta = be32(data + pos + 4);
        pos += 8;
    }
    return true;
}

inline bool parseCtts(const uint8_t* data, size_t start, size_t end, SampleTable& table) {
    if (start + 8 > end) {
        return false;
    }
    int version = data[start];
    uint32_t count = be32(data + start + 4);
    size_t pos = start + 8;
    table.ctts.resize(count);
    for (uint32_t i = 0; i < count; ++i) {
        if (pos + 8 > end) {
            return false;
        }
        table.ctts[i].count = be32(data + pos);
        uint32_t raw = be32(data + pos + 4);
        table.ctts[i].offset = version == 1
                ? static_cast<int32_t>(raw)
                : static_cast<int32_t>(raw & 0x7FFFFFFF);
        pos += 8;
    }
    return true;
}

inline bool parseStss(const uint8_t* data, size_t start, size_t end, SampleTable& table) {
    if (start + 8 > end) {
        return false;
    }
    uint32_t count = be32(data + start + 4);
    size_t pos = start + 8;
    table.syncSamples.resize(count);
    for (uint32_t i = 0; i < count; ++i) {
        if (pos + 4 > end) {
            return false;
        }
        table.syncSamples[i] = be32(data + pos);
        pos += 4;
    }
    return true;
}
inline bool parseMdia(const uint8_t* data, size_t start, size_t end, VideoTrack& track);
inline bool parseTrak(const uint8_t* data, size_t start, size_t end, VideoTrack& track);

inline bool parseStbl(const uint8_t* data, size_t start, size_t end, VideoTrack& track) {
    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type == kStsd) {
            parseStsd(data, box.payload, box.end, track);
        } else if (box.type == kStsz) {
            parseStsz(data, box.payload, box.end, track.table);
        } else if (box.type == kStco) {
            parseStco(data, box.payload, box.end, track.table, false);
        } else if (box.type == kCo64) {
            parseStco(data, box.payload, box.end, track.table, true);
        } else if (box.type == kStsc) {
            parseStsc(data, box.payload, box.end, track.table);
        } else if (box.type == kStts) {
            parseStts(data, box.payload, box.end, track.table);
        } else if (box.type == kCtts) {
            parseCtts(data, box.payload, box.end, track.table);
        } else if (box.type == kStss) {
            parseStss(data, box.payload, box.end, track.table);
        }
    }
    return true;
}

inline bool parseMinf(const uint8_t* data, size_t start, size_t end, VideoTrack& track) {
    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type == kStbl) {
            parseStbl(data, box.payload, box.end, track);
        }
    }
    return true;
}

inline bool parseMdia(const uint8_t* data, size_t start, size_t end, VideoTrack& track) {
    uint32_t handler = 0;
    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type == kMdhd) {
            parseMdhd(data, box.payload, box.end, track);
        } else if (box.type == kHdlr) {
            parseHdlr(data, box.payload, box.end, handler);
        } else if (box.type == kMinf) {
            parseMinf(data, box.payload, box.end, track);
        }
    }
    return handler == kVideo;
}

inline bool parseTrak(const uint8_t* data, size_t start, size_t end, VideoTrack& track) {
    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type == kTkhd) {
            parseTkhd(data, box.payload, box.end, track);
        } else if (box.type == kMdia) {
            if (!parseMdia(data, box.payload, box.end, track)) {
                return false;
            }
        }
    }

    track.table.valid = track.table.sampleCount > 0
            && !track.table.chunkOffsets.empty()
            && !track.table.stsc.empty()
            && !track.table.stts.empty();

    return track.timescale > 0 && track.width > 0 && track.height > 0
           && !track.spsPps.empty();
}

inline bool parseAudioStbl(const uint8_t* data, size_t start, size_t end, AudioTrack& track) {
    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type == kStsd) {
            parseAudioStsd(data, box.payload, box.end, track);
        } else if (box.type == kStsz) {
            parseStsz(data, box.payload, box.end, track.table);
        } else if (box.type == kStco) {
            parseStco(data, box.payload, box.end, track.table, false);
        } else if (box.type == kCo64) {
            parseStco(data, box.payload, box.end, track.table, true);
        } else if (box.type == kStsc) {
            parseStsc(data, box.payload, box.end, track.table);
        } else if (box.type == kStts) {
            parseStts(data, box.payload, box.end, track.table);
        }
    }
    return true;
}

inline bool parseAudioMinf(const uint8_t* data, size_t start, size_t end, AudioTrack& track) {
    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type == kStbl) {
            parseAudioStbl(data, box.payload, box.end, track);
        }
    }
    return true;
}

inline bool parseAudioMdia(const uint8_t* data, size_t start, size_t end, AudioTrack& track) {
    uint32_t handler = 0;
    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type == kMdhd) {
            parseAudioMdhd(data, box.payload, box.end, track);
        } else if (box.type == kHdlr) {
            parseHdlr(data, box.payload, box.end, handler);
        } else if (box.type == kMinf) {
            parseAudioMinf(data, box.payload, box.end, track);
        }
    }
    return handler == kSoun;
}

inline bool parseAudioTrak(const uint8_t* data, size_t start, size_t end, AudioTrack& track) {
    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type == kTkhd) {
            parseAudioTkhd(data, box.payload, box.end, track);
        } else if (box.type == kMdia) {
            if (!parseAudioMdia(data, box.payload, box.end, track)) {
                return false;
            }
        }
    }

    track.table.valid = track.table.sampleCount > 0
            && !track.table.chunkOffsets.empty()
            && !track.table.stsc.empty()
            && !track.table.stts.empty();

    return track.timescale > 0 && track.sampleRate > 0 && track.channels > 0
           && !track.asc.empty();
}

inline bool readTrakHandler(const uint8_t* data, size_t start, size_t end, uint32_t& handler) {
    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type != kMdia) {
            continue;
        }
        size_t innerPos = box.payload;
        MemBox inner;
        while (nextBox(data, box.end, innerPos, inner)) {
            if (inner.type == kHdlr && parseHdlr(data, inner.payload, inner.end, handler)) {
                return true;
            }
        }
    }
    return false;
}

inline bool parseMoov(const std::vector<uint8_t>& data, VideoTrack& out, AudioTrack* audioOut) {
    size_t pos = 0;
    MemBox box;
    bool videoReady = false;
    while (nextBox(data.data(), data.size(), pos, box)) {
        if (box.type != kTrak) {
            continue;
        }
        uint32_t handler = 0;
        if (!readTrakHandler(data.data(), box.payload, box.end, handler)) {
            continue;
        }
        if (handler == kVideo && !videoReady) {
            VideoTrack candidate;
            if (parseTrak(data.data(), box.payload, box.end, candidate)) {
                out = std::move(candidate);
                videoReady = true;
            }
        } else if (handler == kSoun && audioOut != nullptr && audioOut->sampleRate <= 0) {
            AudioTrack candidate;
            if (parseAudioTrak(data.data(), box.payload, box.end, candidate)) {
                *audioOut = std::move(candidate);
            }
        }
    }
    bool audioReady = audioOut != nullptr && audioOut->sampleRate > 0
            && audioOut->channels > 0 && !audioOut->asc.empty();
    return videoReady || audioReady;
}

inline bool parseMoov(const std::vector<uint8_t>& data, VideoTrack& out) {
    return parseMoov(data, out, nullptr);
}

inline bool buildSamplesFromTable(const SampleTable& table, uint32_t timescale,
                           std::vector<Sample>& samples) {
    if (!table.valid || timescale == 0 || table.sampleCount == 0) {
        return false;
    }

    std::vector<uint64_t> dts(table.sampleCount);
    std::vector<uint32_t> durations(table.sampleCount);
    size_t index = 0;
    uint64_t time = 0;
    for (const SttsEntry& entry : table.stts) {
        for (uint32_t i = 0; i < entry.count && index < table.sampleCount; ++i) {
            dts[index] = time;
            durations[index] = entry.delta;
            time += entry.delta;
            ++index;
        }
    }
    if (index != table.sampleCount) {
        return false;
    }

    std::vector<int32_t> cts(table.sampleCount, 0);
    if (!table.ctts.empty()) {
        index = 0;
        for (const CttsEntry& entry : table.ctts) {
            for (uint32_t i = 0; i < entry.count && index < table.sampleCount; ++i) {
                cts[index++] = entry.offset;
            }
        }
    }

    std::vector<uint8_t> sync(table.sampleCount, table.syncSamples.empty() ? 1 : 0);
    for (uint32_t sample : table.syncSamples) {
        if (sample >= 1 && sample <= table.sampleCount) {
            sync[sample - 1] = 1;
        }
    }

    samples.clear();
    samples.reserve(table.sampleCount);

    size_t sampleIndex = 0;
    for (size_t chunk = 0; chunk < table.chunkOffsets.size() && sampleIndex < table.sampleCount; ++chunk) {
        size_t entry = 0;
        while (entry + 1 < table.stsc.size() && table.stsc[entry + 1].firstChunk <= chunk + 1) {
            ++entry;
        }
        uint32_t perChunk = table.stsc[entry].samplesPerChunk;
        uint64_t offset = table.chunkOffsets[chunk];

        for (uint32_t i = 0; i < perChunk && sampleIndex < table.sampleCount; ++i, ++sampleIndex) {
            uint32_t size = table.uniformSize != 0
                    ? table.uniformSize
                    : (sampleIndex < table.sizes.size() ? table.sizes[sampleIndex] : 0);
            if (size == 0) {
                continue;
            }

            int64_t ptsUnits = static_cast<int64_t>(dts[sampleIndex]) + cts[sampleIndex];
            if (ptsUnits < 0) {
                ptsUnits = 0;
            }

            Sample sample;
            sample.offset = offset;
            sample.size = size;
            sample.dtsUs = static_cast<int64_t>(dts[sampleIndex]) * 1000000LL / timescale;
            sample.ptsUs = ptsUnits * 1000000LL / timescale;
            sample.durationUs = static_cast<uint32_t>(
                    static_cast<uint64_t>(durations[sampleIndex]) * 1000000ull / timescale);
            sample.sync = sync[sampleIndex] != 0;
            samples.push_back(sample);

            offset += size;
        }
    }

    return !samples.empty();
}

inline bool buildStandardSamples(VideoTrack& track) {
    return buildSamplesFromTable(track.table, track.timescale, track.samples);
}

inline bool buildStandardAudioSamples(AudioTrack& track) {
    return buildSamplesFromTable(track.table, track.timescale, track.samples);
}

struct Tfhd {
    uint32_t trackId = 0;
    uint32_t flags = 0;
    uint64_t baseDataOffset = 0;
    bool hasBaseDataOffset = false;
    uint32_t defaultDuration = 0;
    uint32_t defaultSize = 0;
    uint32_t defaultFlags = 0;
};

inline bool parseTfhd(const uint8_t* data, size_t start, size_t end, Tfhd& out) {
    if (start + 8 > end) {
        return false;
    }
    out.flags = be32(data + start) & 0xFFFFFF;
    out.trackId = be32(data + start + 4);
    size_t pos = start + 8;

    if (out.flags & 0x000001) {
        if (pos + 8 > end) {
            return false;
        }
        out.baseDataOffset = be64(data + pos);
        out.hasBaseDataOffset = true;
        pos += 8;
    }
    if (out.flags & 0x000002) {
        pos += 4;
    }
    if (out.flags & 0x000008) {
        if (pos + 4 > end) {
            return false;
        }
        out.defaultDuration = be32(data + pos);
        pos += 4;
    }
    if (out.flags & 0x000010) {
        if (pos + 4 > end) {
            return false;
        }
        out.defaultSize = be32(data + pos);
        pos += 4;
    }
    if (out.flags & 0x000020) {
        if (pos + 4 > end) {
            return false;
        }
        out.defaultFlags = be32(data + pos);
    }
    return true;
}

inline bool parseTfdt(const uint8_t* data, size_t start, size_t end, uint64_t& baseTime) {
    if (start + 8 > end) {
        return false;
    }
    int version = data[start];
    if (version == 1) {
        if (start + 12 > end) {
            return false;
        }
        baseTime = be64(data + start + 4);
    } else {
        baseTime = be32(data + start + 4);
    }
    return true;
}

inline bool parseTrun(const uint8_t* data, size_t start, size_t end, const Tfhd& tfhd,
               uint64_t baseTime, uint64_t moofStart, uint64_t moofSize,
               uint32_t trackId, uint32_t timescale, uint64_t& dtsCursor,
               std::vector<Sample>& samples) {
    if (start + 8 > end) {
        return false;
    }

    int version = data[start];
    uint32_t flags = be32(data + start) & 0xFFFFFF;
    uint32_t count = be32(data + start + 4);
    size_t pos = start + 8;

    int32_t dataOffset = 0;
    bool hasDataOffset = (flags & 0x000001) != 0;
    if (hasDataOffset) {
        if (pos + 4 > end) {
            return false;
        }
        dataOffset = static_cast<int32_t>(be32(data + pos));
        pos += 4;
    }

    uint32_t firstFlags = 0;
    if (flags & 0x000004) {
        if (pos + 4 > end) {
            return false;
        }
        firstFlags = be32(data + pos);
        pos += 4;
    }

    int64_t offset;
    if (tfhd.hasBaseDataOffset) {
        offset = static_cast<int64_t>(tfhd.baseDataOffset);
        if (hasDataOffset) {
            offset += dataOffset;
        }
    } else if (hasDataOffset) {
        offset = static_cast<int64_t>(moofStart) + dataOffset;
    } else {
        offset = static_cast<int64_t>(moofStart + moofSize + 8);
    }

    uint64_t dts = baseTime;
    for (uint32_t i = 0; i < count && pos <= end; ++i) {
        uint32_t duration = tfhd.defaultDuration;
        uint32_t size = tfhd.defaultSize;
        uint32_t sampleFlags = tfhd.defaultFlags;
        int64_t compositionOffset = 0;

        if (flags & 0x000100) {
            if (pos + 4 > end) {
                break;
            }
            duration = be32(data + pos);
            pos += 4;
        }
        if (flags & 0x000200) {
            if (pos + 4 > end) {
                break;
            }
            size = be32(data + pos);
            pos += 4;
        }
        if (flags & 0x000400) {
            if (pos + 4 > end) {
                break;
            }
            sampleFlags = be32(data + pos);
            pos += 4;
        }
        if (flags & 0x000800) {
            if (pos + 4 > end) {
                break;
            }
            int32_t raw = static_cast<int32_t>(be32(data + pos));
            compositionOffset = version == 1 ? raw : static_cast<uint32_t>(raw);
            pos += 4;
        }

        if (i == 0 && (flags & 0x000004)) {
            sampleFlags = firstFlags;
        }

        if (tfhd.trackId == trackId && size > 0 && offset >= 0) {
            int64_t ptsUnits = static_cast<int64_t>(dts) + compositionOffset;
            if (ptsUnits < 0) {
                ptsUnits = 0;
            }
            Sample sample;
            sample.offset = static_cast<uint64_t>(offset);
            sample.size = size;
            sample.dtsUs = timescale > 0
                    ? static_cast<int64_t>(dts) * 1000000LL / timescale
                    : 0;
            sample.ptsUs = timescale > 0 ? ptsUnits * 1000000LL / timescale : 0;
            sample.durationUs = timescale > 0
                    ? static_cast<uint32_t>(static_cast<uint64_t>(duration) * 1000000ull / timescale)
                    : 0;
            sample.sync = (sampleFlags & 0x00010000) == 0;
            samples.push_back(sample);
        }

        offset += size;
        dts += duration;
        dtsCursor = dts;
    }
    return true;
}

inline bool parseTraf(const uint8_t* data, size_t start, size_t end, uint64_t moofStart,
               uint64_t moofSize, uint32_t videoTrackId, uint32_t videoTimescale,
               std::vector<Sample>& videoSamples, uint32_t audioTrackId,
               uint32_t audioTimescale, std::vector<Sample>& audioSamples) {
    Tfhd tfhd;
    uint64_t baseTime = 0;
    bool hasTfhd = false;
    bool hasTfdt = false;

    struct TrunBox {
        size_t start;
        size_t end;
    };
    std::vector<TrunBox> truns;

    size_t pos = start;
    MemBox box;
    while (nextBox(data, end, pos, box)) {
        if (box.type == kTfhd) {
            hasTfhd = parseTfhd(data, box.payload, box.end, tfhd);
        } else if (box.type == kTfdt) {
            hasTfdt = parseTfdt(data, box.payload, box.end, baseTime);
        } else if (box.type == kTrun) {
            truns.push_back({box.payload, box.end});
        }
    }

    if (!hasTfhd) {
        return false;
    }
    if (!hasTfdt) {
        baseTime = 0;
    }

    uint64_t dtsCursor = baseTime;
    for (const TrunBox& trun : truns) {
        if (videoTrackId != 0 && tfhd.trackId == videoTrackId) {
            if (!parseTrun(data, trun.start, trun.end, tfhd, dtsCursor, moofStart, moofSize,
                           videoTrackId, videoTimescale, dtsCursor, videoSamples)) {
                return false;
            }
        } else if (audioTrackId != 0 && tfhd.trackId == audioTrackId) {
            if (!parseTrun(data, trun.start, trun.end, tfhd, dtsCursor, moofStart, moofSize,
                           audioTrackId, audioTimescale, dtsCursor, audioSamples)) {
                return false;
            }
        }
    }
    return true;
}

inline bool parseMoof(const std::vector<uint8_t>& data, uint64_t moofStart, uint64_t moofSize,
               uint32_t videoTrackId, uint32_t videoTimescale, std::vector<Sample>& videoSamples,
               uint32_t audioTrackId, uint32_t audioTimescale, std::vector<Sample>& audioSamples) {
    size_t pos = 0;
    MemBox box;
    while (nextBox(data.data(), data.size(), pos, box)) {
        if (box.type == kTraf) {
            parseTraf(data.data(), box.payload, box.end, moofStart, moofSize,
                      videoTrackId, videoTimescale, videoSamples,
                      audioTrackId, audioTimescale, audioSamples);
        }
    }
    return true;
}

} // namespace detail

/**
 * 扫描整个 MP4/fMP4 文件，构建视频样本索引。
 * audioOut 非空时同时构建第一条 AAC 音频轨的样本索引。
 * 成功返回 true；不是可解析的 MP4 或没有可用的 H.264 视频轨时返回 false。
 */
inline bool open(FILE* file, uint64_t fileSize, VideoTrack& out, AudioTrack* audioOut) {
    using namespace detail;

    // 第一遍：找到 moov，解析轨道配置
    bool hasMoov = false;
    uint64_t pos = 0;
    while (pos + 8 <= fileSize) {
        Header header;
        if (!readHeader(file, pos, fileSize, header)) {
            break;
        }
        if (header.type == kMoov) {
            std::vector<uint8_t> payload;
            AudioTrack audio;
            if (!readPayload(file, header, payload)
                || !parseMoov(payload, out, audioOut == nullptr ? nullptr : &audio)) {
                return false;
            }
            if (audioOut != nullptr && audio.sampleRate > 0) {
                *audioOut = std::move(audio);
            }
            hasMoov = true;
            break;
        }
        pos = header.end;
    }
    if (!hasMoov) {
        return false;
    }

    // 第二遍：解析所有 moof
    pos = 0;
    bool hasMoof = false;
    std::vector<Sample> unusedSamples;
    while (pos + 8 <= fileSize) {
        Header header;
        if (!readHeader(file, pos, fileSize, header)) {
            break;
        }
        if (header.type == kMoof) {
            std::vector<uint8_t> payload;
            if (readPayload(file, header, payload)) {
                bool hasAudio = audioOut != nullptr && audioOut->sampleRate > 0;
                std::vector<Sample>& audioSamples = hasAudio ? audioOut->samples : unusedSamples;
                parseMoof(payload, header.start, header.end - header.start,
                          out.id, out.timescale, out.samples,
                          hasAudio ? audioOut->id : 0,
                          hasAudio ? audioOut->timescale : 0,
                          audioSamples);
                hasMoof = true;
            }
        }
        pos = header.end;
    }

    if (audioOut != nullptr && audioOut->sampleRate > 0) {
        if (!hasMoof || audioOut->samples.empty()) {
            buildStandardAudioSamples(*audioOut);
        }
    }

    bool videoReady;
    if (hasMoof) {
        videoReady = !out.samples.empty();
    } else {
        videoReady = detail::buildStandardSamples(out);
    }
    bool audioReady = audioOut != nullptr && audioOut->sampleRate > 0
            && !audioOut->samples.empty();
    return videoReady || audioReady;
}

inline bool open(FILE* file, uint64_t fileSize, VideoTrack& out) {
    return open(file, fileSize, out, nullptr);
}

} // namespace skydiao_fmp4

#endif // SKYDIAO_FMP4DEMUX_HPP
