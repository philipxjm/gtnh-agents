package com.philipxjm.agents;

import java.io.IOException;

import net.minecraft.item.ItemStack;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.Packet;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.C01PacketChatMessage;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.network.play.client.C0BPacketEntityAction;
import net.minecraft.network.play.client.C0DPacketCloseWindow;
import net.minecraft.network.play.client.C0EPacketClickWindow;
import net.minecraft.network.play.client.C0FPacketConfirmTransaction;
import net.minecraft.network.play.client.C16PacketClientStatus;

import io.netty.buffer.Unpooled;

/**
 * What an agent does, it does as a client would: by the packet a client sends, handed to the server's own handler
 * for it. So an agent's act passes every check a player's does (reach, spawn protection, the events mods cancel, what
 * mods have patched into the handler), and nothing here needs to know them. The packets are made as the wire makes
 * them (their fields read from a buffer): their convenient constructors exist on clients only.
 */
final class Packets {

    static final int DIG_START = 0, DIG_ABORT = 1, DIG_FINISH = 2, DROP_STACK = 3, DROP_ONE = 4, RELEASE_USE = 5;
    static final int SNEAK = 1, UNSNEAK = 2, LEAVE_BED = 3, SPRINT = 4, UNSPRINT = 5;

    private Packets() {}

    private interface Body {

        void write(PacketBuffer b) throws IOException;
    }

    private static <P extends Packet> P read(P packet, Body body) {
        PacketBuffer b = new PacketBuffer(Unpooled.buffer());
        try {
            body.write(b);
            packet.readPacketData(b);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            b.release();
        }
        return packet;
    }

    static void dig(NetHandlerPlayServer h, int status, int x, int y, int z, int side) {
        h.processPlayerDigging(read(new C07PacketPlayerDigging(), b -> {
            b.writeByte(status);
            b.writeInt(x);
            b.writeByte(y);
            b.writeInt(z);
            b.writeByte(side);
        }));
    }

    /** A right click on a block's side (hit: where on the block, 0-1 a side); side 255 is a right click on nothing. */
    static void place(NetHandlerPlayServer h, int x, int y, int z, int side, ItemStack held, float hx, float hy, float hz) {
        h.processPlayerBlockPlacement(read(new C08PacketPlayerBlockPlacement(), b -> {
            b.writeInt(x);
            b.writeByte(y);
            b.writeInt(z);
            b.writeByte(side);
            b.writeItemStackToBuffer(held);
            b.writeByte((int) (hx * 16F));
            b.writeByte((int) (hy * 16F));
            b.writeByte((int) (hz * 16F));
        }));
    }

    static void useItem(NetHandlerPlayServer h, ItemStack held) {
        place(h, -1, 255, -1, 255, held, 0F, 0F, 0F);
    }

    static void held(NetHandlerPlayServer h, int slot) {
        h.processHeldItemChange(read(new C09PacketHeldItemChange(), b -> b.writeShort(slot)));
    }

    static void useEntity(NetHandlerPlayServer h, int entityId, boolean attack) {
        h.processUseEntity(read(new C02PacketUseEntity(), b -> {
            b.writeInt(entityId);
            b.writeByte(attack ? 1 : 0);
        }));
    }

    static void entityAction(NetHandlerPlayServer h, int action) {
        h.processEntityAction(read(new C0BPacketEntityAction(), b -> {
            b.writeInt(h.playerEntity.getEntityId());
            b.writeByte(action);
            b.writeInt(0);
        }));
    }

    static void swing(NetHandlerPlayServer h) {
        h.processAnimation(read(new C0APacketAnimation(), b -> {
            b.writeInt(h.playerEntity.getEntityId());
            b.writeByte(1);
        }));
    }

    static void closeWindow(NetHandlerPlayServer h) {
        h.processCloseWindow(read(new C0DPacketCloseWindow(), b -> b.writeByte(h.playerEntity.openContainer.windowId)));
    }

    /**
     * A click in the open window. A client says what it expects to end up holding and the server, when it differs,
     * stops heeding the window till the client owns up to the correction; the agent expects nothing and owns up at once.
     */
    static void click(NetHandlerPlayServer h, int slot, int button, int mode, short action) {
        int window = h.playerEntity.openContainer.windowId;
        h.processClickWindow(read(new C0EPacketClickWindow(), b -> {
            b.writeByte(window);
            b.writeShort(slot);
            b.writeByte(button);
            b.writeShort(action);
            b.writeByte(mode);
            b.writeItemStackToBuffer(null);
        }));
        h.processConfirmTransaction(read(new C0FPacketConfirmTransaction(), b -> {
            b.writeByte(window);
            b.writeShort(action);
            b.writeByte(1);
        }));
    }

    static void respawn(NetHandlerPlayServer h) {
        h.processClientStatus(read(new C16PacketClientStatus(), b -> b.writeByte(0)));
    }

    static void chat(NetHandlerPlayServer h, String text) {
        h.processChatMessage(read(new C01PacketChatMessage(), b -> b.writeStringToBuffer(text)));
    }
}
