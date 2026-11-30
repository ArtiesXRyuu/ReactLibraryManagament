export default interface History {
    id: number;
    checkoutDate: string;
    returnedDate: string;
    title: string;
    author?: string | null;
    description?: string | null;
    img?: string | null;
}
