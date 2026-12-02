export default interface Message {
    id: number;
    title: string;
    question: string;
    response: string | null;
    closed: boolean;
}
